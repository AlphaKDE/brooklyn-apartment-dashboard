package dev.alphakde.aptdash.service;

import dev.alphakde.aptdash.domain.Listing;
import dev.alphakde.aptdash.domain.ListingRepository;
import dev.alphakde.aptdash.service.ListingEmailParser.ParsedListing;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Enriches parsed listings with location, commute and stabilized status, then stores them. */
@Service
public class IngestService {
    public record Counts(int added, int updated) {}

    private final ListingRepository listings;
    private final GeocodeService geocoder;
    private final CommuteService commute;
    private final StabilizedService stabilized;
    private final BuildingRecordService buildings;
    private final CrimeService crime;

    public IngestService(ListingRepository listings, GeocodeService geocoder, CommuteService commute,
                         StabilizedService stabilized, BuildingRecordService buildings, CrimeService crime) {
        this.crime = crime;
        this.listings = listings;
        this.geocoder = geocoder;
        this.commute = commute;
        this.stabilized = stabilized;
        this.buildings = buildings;
    }

    static final Duration BUILDING_RECORD_TTL = Duration.ofDays(7);
    /** NYPD data is published quarterly; a monthly refresh is plenty. */
    static final Duration CRIME_TTL = Duration.ofDays(30);

    /** Listings with a location in NYC but no nearby-crime counts yet, or stale ones. */
    public List<Long> needingCrimeCheck() {
        if (!crime.enabled()) return List.of();
        Instant fresh = Instant.now().minus(CRIME_TTL);
        return listings.findAll().stream()
                .filter(l -> l.lat != null && l.lon != null && !NOT_IN_NYC.equals(l.borough))
                .filter(l -> l.crimeCheckedAt == null || !l.crimeCheckedAt.isAfter(fresh))
                .map(l -> l.id)
                .toList();
    }

    /** Fetches and saves one listing's nearby-crime counts, outside any transaction (see {@link #checkBuilding(Long)}). */
    public boolean checkCrime(Long id) {
        Listing before = listings.findById(id).orElse(null);
        if (before == null || before.lat == null || before.lon == null) return false;
        CrimeService.Counts c;
        try {
            c = crime.fetch(before.lat, before.lon, LocalDate.now());
        } catch (RuntimeException e) {
            return false; // city API down or slow: try again after the next pull
        }
        Listing l = listings.findById(id).orElse(null);
        if (l == null || !java.util.Objects.equals(l.lat, before.lat) || !java.util.Objects.equals(l.lon, before.lon)) return false;
        l.crimeViolent = c.violent();
        l.crimeFelonies = c.felonies();
        l.crimeShootings = c.shootings();
        l.crimeCheckedAt = Instant.now();
        listings.save(l);
        return true;
    }

    /** Re-checks every listing's building record (and finds the building ids of older listings). */
    @Transactional
    public int refreshBuildings() {
        int checked = 0;
        for (Listing l : listings.findAll()) {
            if (l.bbl == null && !NOT_IN_NYC.equals(l.borough)) {
                try {
                    var place = locate(l.address, l.neighborhood);
                    if (place != null) {
                        l.bbl = place.bbl();
                        l.bin = place.bin();
                    }
                } catch (RuntimeException e) {
                    continue;
                }
            }
            l.buildingCheckedAt = null;
            if (checkBuilding(l)) checked++;
        }
        return checked;
    }

    /** Fetches the building record when it's missing or stale. False when there's nothing to look up or the city API fails. */
    boolean checkBuilding(Listing l) {
        if (l.bbl == null && l.bin == null) return false;
        if (l.buildingCheckedAt != null && l.buildingCheckedAt.isAfter(Instant.now().minus(BUILDING_RECORD_TTL))) return true;
        try {
            buildings.apply(l, buildings.fetch(l.bin, l.bbl, LocalDate.now()));
            return true;
        } catch (RuntimeException e) {
            return false; // city API down or slow: keep the old record and try next time
        }
    }

    /** Listings that have building ids but no record yet, or a stale one. */
    public List<Long> needingBuildingCheck() {
        Instant fresh = Instant.now().minus(BUILDING_RECORD_TTL);
        return listings.findAll().stream()
                .filter(l -> l.bbl != null || l.bin != null)
                .filter(l -> l.buildingCheckedAt == null || !l.buildingCheckedAt.isAfter(fresh))
                .map(l -> l.id)
                .toList();
    }

    /**
     * Fetches one listing's building record and saves it. Runs outside any long transaction:
     * the lookup can take a minute, and the listing is re-read afterwards so an email import that
     * happened meanwhile isn't overwritten.
     */
    public boolean checkBuilding(Long id) {
        Listing before = listings.findById(id).orElse(null);
        if (before == null || (before.bbl == null && before.bin == null)) return false;
        BuildingRecordService.Record r;
        try {
            r = buildings.fetch(before.bin, before.bbl, LocalDate.now());
        } catch (RuntimeException e) {
            return false; // city API down or slow: try again after the next pull
        }
        Listing l = listings.findById(id).orElse(null);
        if (l == null || !java.util.Objects.equals(l.bbl, before.bbl) || !java.util.Objects.equals(l.bin, before.bin)) {
            return false; // deleted or relocated while we waited
        }
        buildings.apply(l, r);
        listings.save(l);
        return true;
    }

    @Transactional
    public Counts ingest(Collection<ParsedListing> items) {
        Set<String> stabilizedKeys = stabilized.keys();
        Map<String, Listing> bySpelling = null; // built on first need
        int added = 0, updated = 0;
        for (ParsedListing p : items) {
            if (p.address() == null || p.address().isBlank()) continue;
            String key = Listing.unitKey(p.address());
            Listing l = listings.findByUnitKey(key).orElse(null);
            if (l == null) {
                // The same unit from another site, spelled differently ("S 11th St" vs "South 11th Street").
                if (bySpelling == null) {
                    bySpelling = new java.util.HashMap<>();
                    for (Listing x : listings.findAll()) bySpelling.putIfAbsent(matchKey(x.address), x);
                }
                l = bySpelling.get(matchKey(p.address()));
            }
            boolean isNew = l == null;
            if (isNew) {
                l = new Listing();
                l.address = p.address();
                l.unitKey = key;
            }
            // Refresh what the source knows; never touch status, notes or confirmed washer/dryer.
            // A unit first found on one site keeps that site's link when another site lists it too.
            boolean sameSource = isNew || l.source == null || l.source.equals(p.source());
            if (p.price() != null) l.price = p.price();
            if (p.beds() != null) l.beds = p.beds();
            if (p.baths() != null) l.baths = p.baths();
            if (p.url() != null && (sameSource || l.url == null)) l.url = p.url();
            if (p.source() != null && sameSource) l.source = p.source();
            if (p.raw() != null && sameSource) l.raw = p.raw();
            if (p.neighborhood() != null && !sameName(p.neighborhood(), l.neighborhood)) {
                // The email names a different neighborhood than the stored location: locate it again.
                l.lat = l.lon = l.commuteMin = null;
                l.borough = l.commuteVia = l.bbl = l.bin = null;
                l.buildingCheckedAt = null;
            }
            if (p.neighborhood() != null) l.neighborhood = p.neighborhood(); // the listing site's spelling
            applyMarketStatus(l, p);
            applyFeatures(l, p.features());
            enrich(l, stabilizedKeys);
            listings.save(l);
            if (bySpelling != null) bySpelling.putIfAbsent(matchKey(l.address), l);
            if (isNew) added++;
            else updated++;
        }
        return new Counts(added, updated);
    }

    /**
     * Off the market once an email says "Rented" / "De-listed"; back on only if a newer email
     * shows it active again (re-pulls replay old alerts, which must not undo a later update).
     */
    static void applyMarketStatus(Listing l, ParsedListing p) {
        Instant seen = p.seenAt() != null ? p.seenAt() : Instant.now();
        if (l.lastSeenAt == null || seen.isAfter(l.lastSeenAt)) l.lastSeenAt = seen;
        if (p.offMarket()) {
            if (!l.offMarket || l.offMarketSince == null || seen.isAfter(l.offMarketSince)) l.offMarketSince = seen;
            l.offMarket = true;
        } else if (l.offMarket && l.offMarketSince != null && seen.isAfter(l.offMarketSince)) {
            l.offMarket = false;
            l.offMarketSince = null;
        }
    }

    private static Boolean merge(Boolean current, Boolean seen) {
        return Boolean.TRUE.equals(seen) ? Boolean.TRUE : current;
    }

    static void applyFeatures(Listing l, Map<String, Boolean> f) {
        if (f == null) return;
        if (!l.wdConfirmed) l.washerDryer = merge(l.washerDryer, f.get("washerDryer"));
        l.gym = merge(l.gym, f.get("gym"));
        l.doorman = merge(l.doorman, f.get("doorman"));
        l.noFee = merge(l.noFee, f.get("noFee"));
        l.concession = merge(l.concession, f.get("concession"));
        l.newDev = merge(l.newDev, f.get("newDev"));
        l.roof = merge(l.roof, f.get("roof"));
    }

    void enrich(Listing l, Set<String> stabilizedKeys) {
        if (l.lat == null) {
            try {
                var place = locate(l.address, l.neighborhood);
                if (place != null) {
                    l.lat = place.lat();
                    l.lon = place.lon();
                    l.borough = place.borough();
                    l.bbl = place.bbl();
                    l.bin = place.bin();
                    if (l.neighborhood == null) l.neighborhood = place.neighborhood();
                } else {
                    l.borough = NOT_IN_NYC;
                }
            } catch (RuntimeException e) {
                // network trouble: keep the listing; the UI shows "commute unknown"
            }
        }
        if (l.lat != null && l.commuteMin == null) {
            var c = commute.estimate(l.lat, l.lon);
            if (c != null) {
                l.commuteMin = c.minutes();
                l.commuteVia = c.via();
            }
        }
        String building = AddressNormalizer.normalize(l.address);
        l.stabilized = building != null && stabilizedKeys.contains(building);
        // The building record is fetched later by BuildingCheckService: the city's API is slow, and
        // waiting for it here kept new listings out of the table until every lookup finished.
    }

    private static final java.util.regex.Pattern UNIT_PART = java.util.regex.Pattern.compile(
            "(?:#|\\bAPT\\b|\\bUNIT\\b|\\bSUITE\\b|\\bSTE\\b|\\bFL(?:OOR)?\\b)\\s*([A-Z0-9-]*)");

    /**
     * Building and unit in one canonical spelling, for matching a unit across sites:
     * "53 South 11th Street #6D" and "53 S 11th St APT 6D" both become "53 S 11 ST|6D".
     */
    public static String matchKey(String address) {
        if (address == null) return null;
        String first = address.split(",")[0].toUpperCase(Locale.ROOT);
        var m = UNIT_PART.matcher(first);
        boolean hasUnit = m.find();
        String building = AddressNormalizer.normalize(hasUnit ? first.substring(0, m.start()) : first);
        if (building == null) return Listing.unitKey(address);
        String unit = hasUnit ? (first.substring(m.start()).startsWith("FL") ? "FL" : "") + m.group(1) : "";
        return building + "|" + unit.replace("-", "");
    }

    /** The building part of an address as typed, e.g. "53 South 11th Street" for "53 South 11th Street #6D, Brooklyn". */
    public static String buildingAddress(String address) {
        if (address == null) return null;
        String first = address.split(",")[0];
        var m = UNIT_PART.matcher(first.toUpperCase(Locale.ROOT));
        return (m.find() ? first.substring(0, m.start()) : first).trim();
    }

    /** The building in canonical spelling ("53 S 11 ST"), or null when it can't be normalized. */
    public static String buildingKey(String address) {
        return address == null ? null : AddressNormalizer.normalize(buildingAddress(address));
    }

    /** Borough for an address GeoSearch can't place in NYC, e.g. a Jersey City listing. */
    public static final String NOT_IN_NYC = "Not found in NYC";
    static final List<String> BOROUGHS = List.of("Brooklyn", "Manhattan", "Queens", "Bronx", "Staten Island");

    /**
     * Alert emails give a street address without a borough, and many street names exist in several
     * boroughs. Try each borough and keep results whose house number matches (GeoSearch otherwise
     * falls back to a different building). Prefer the one in the neighborhood the email names.
     */
    GeocodeService.Place locate(String address, String neighborhood) {
        if (address.contains(",")) return geocoder.geocode(address); // typed by hand, with the city
        String number = houseNumber(address);
        GeocodeService.Place first = null;
        for (String borough : BOROUGHS) {
            var p = geocoder.geocode(address + ", " + borough + ", NY");
            if (p == null) continue;
            if (p.label() != null && !houseNumber(p.label()).equals(number)) continue;
            if (neighborhood == null || sameName(neighborhood, p.neighborhood())) return p;
            if (first == null) first = p;
        }
        return first;
    }

    static String houseNumber(String address) {
        String[] tokens = address.trim().split("\\s+", 2);
        return tokens[0].toUpperCase(Locale.ROOT);
    }

    /** "Cypress Hills" vs "Cypres Hills", "Prospect-Lefferts Gardens" vs "Prospect Lefferts Gardens". */
    static boolean sameName(String a, String b) {
        if (a == null || b == null) return false;
        String x = a.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
        String y = b.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
        return !x.isEmpty() && !y.isEmpty() && editDistance(x, y) <= 2;
    }

    private static int editDistance(String a, String b) {
        int[] prev = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            int[] cur = new int[b.length() + 1];
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            prev = cur;
        }
        return prev[b.length()];
    }

    @Transactional
    public int rematchStabilized() {
        Set<String> keys = stabilized.keys();
        int hits = 0;
        for (Listing l : listings.findAll()) {
            String building = AddressNormalizer.normalize(l.address);
            l.stabilized = building != null && keys.contains(building);
            if (l.stabilized) hits++;
        }
        return hits;
    }
}
