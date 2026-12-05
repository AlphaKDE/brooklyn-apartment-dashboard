package dev.alphakde.aptdash.service;

import dev.alphakde.aptdash.domain.Listing;
import dev.alphakde.aptdash.domain.ListingRepository;
import dev.alphakde.aptdash.service.ListingEmailParser.ParsedListing;
import java.util.Collection;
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

    public IngestService(ListingRepository listings, GeocodeService geocoder, CommuteService commute,
                         StabilizedService stabilized) {
        this.listings = listings;
        this.geocoder = geocoder;
        this.commute = commute;
        this.stabilized = stabilized;
    }

    @Transactional
    public Counts ingest(Collection<ParsedListing> items) {
        Set<String> stabilizedKeys = stabilized.keys();
        int added = 0, updated = 0;
        for (ParsedListing p : items) {
            if (p.address() == null || p.address().isBlank()) continue;
            String key = Listing.unitKey(p.address());
            Listing l = listings.findByUnitKey(key).orElse(null);
            boolean isNew = l == null;
            if (isNew) {
                l = new Listing();
                l.address = p.address();
                l.unitKey = key;
            }
            // Refresh what the source knows; never touch status, notes or confirmed washer/dryer.
            if (p.price() != null) l.price = p.price();
            if (p.beds() != null) l.beds = p.beds();
            if (p.baths() != null) l.baths = p.baths();
            if (p.url() != null) l.url = p.url();
            if (p.source() != null) l.source = p.source();
            if (p.raw() != null) l.raw = p.raw();
            applyFeatures(l, p.features());
            enrich(l, stabilizedKeys);
            listings.save(l);
            if (isNew) added++;
            else updated++;
        }
        return new Counts(added, updated);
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
            String query = l.address.contains(",") ? l.address : l.address + ", New York, NY";
            try {
                var place = geocoder.geocode(query);
                if (place != null) {
                    l.lat = place.lat();
                    l.lon = place.lon();
                    if (l.borough == null) l.borough = place.borough();
                    if (l.neighborhood == null) l.neighborhood = place.neighborhood();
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
