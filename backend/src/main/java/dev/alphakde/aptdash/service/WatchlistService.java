package dev.alphakde.aptdash.service;

import dev.alphakde.aptdash.domain.Listing;
import dev.alphakde.aptdash.domain.ListingRepository;
import dev.alphakde.aptdash.domain.WatchedBuilding;
import dev.alphakde.aptdash.domain.WatchedBuildingRepository;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Starred buildings. Starring a listing watches its whole building, so a different unit listed
 * there later (say, next spring) is matched to it.
 */
@Service
public class WatchlistService {
    public record Unit(long id, String address, Integer price, Double beds, Double baths, String url,
                       boolean offMarket, Instant firstSeen, String status) {}

    /** newUnits: units on the market that were first seen after the building was starred. */
    public record WatchView(long id, String address, String neighborhood, String borough, String notes,
                            Instant createdAt, boolean stabilized, ScoringService.Building building,
                            ScoringService.Safety safety, int onMarket, int newUnits, List<Unit> units) {}

    private final WatchedBuildingRepository repo;
    private final ListingRepository listings;

    public WatchlistService(WatchedBuildingRepository repo, ListingRepository listings) {
        this.repo = repo;
        this.listings = listings;
    }

    public List<WatchedBuilding> all() {
        return repo.findAll();
    }

    /** Same building: equal NYC building ids when both are known, else the same street address and borough. */
    public static boolean matches(WatchedBuilding w, Listing l) {
        String bin = realBin(l.bin);
        if (w.bin != null && bin != null) return w.bin.equals(bin);
        if (!w.buildingKey.equals(IngestService.buildingKey(l.address))) return false;
        return w.borough == null || l.borough == null || w.borough.equals(l.borough);
    }

    public static Optional<WatchedBuilding> find(List<WatchedBuilding> watched, Listing l) {
        return watched.stream().filter(w -> matches(w, l)).findFirst();
    }

    /** Watches the listing's building; returns the existing entry if it is already watched. */
    public WatchedBuilding watch(Listing l) {
        var existing = find(all(), l);
        if (existing.isPresent()) return existing.get();
        String key = IngestService.buildingKey(l.address);
        var w = new WatchedBuilding();
        w.buildingKey = key != null ? key : Listing.unitKey(IngestService.buildingAddress(l.address));
        w.bin = realBin(l.bin);
        w.address = IngestService.buildingAddress(l.address);
        w.borough = l.borough;
        w.neighborhood = l.neighborhood;
        return repo.save(w);
    }

    public void unwatch(long id) {
        repo.deleteById(id);
    }

    public Optional<WatchedBuilding> setNotes(long id, String notes) {
        return repo.findById(id).map(w -> {
            w.notes = notes == null ? "" : notes;
            return repo.save(w);
        });
    }

    /** Every watched building with the units seen there, newest starred first. */
    public List<WatchView> views() {
        List<Listing> all = listings.findAll();
        int[] ranks = ScoringService.crimeRanks(all);
        return all().stream()
                .sorted(Comparator.comparing((WatchedBuilding w) -> w.createdAt).reversed())
                .map(w -> view(w, all.stream().filter(l -> matches(w, l)).toList(), ranks))
                .toList();
    }

    private WatchView view(WatchedBuilding w, List<Listing> here, int[] ranks) {
        if (w.bin == null) { // learn the building id once a unit's NYC record has been checked
            here.stream().map(l -> realBin(l.bin)).filter(Objects::nonNull).findFirst().ifPresent(b -> {
                w.bin = b;
                repo.save(w);
            });
        }
        var units = here.stream()
                .sorted(Comparator.comparing((Listing l) -> l.firstSeen, Comparator.nullsLast(Comparator.reverseOrder())))
                .map(l -> new Unit(l.id, l.address, l.price, l.beds, l.baths, l.url, l.offMarket, l.firstSeen, l.status))
                .toList();
        var record = here.stream().filter(l -> l.buildingCheckedAt != null)
                .max(Comparator.comparing(l -> l.buildingCheckedAt))
                .map(ScoringService::building).orElse(null);
        var safety = here.stream().filter(l -> l.crimeCheckedAt != null)
                .max(Comparator.comparing(l -> l.crimeCheckedAt))
                .map(l -> ScoringService.safety(l, ranks, 0)).orElse(null);
        int onMarket = (int) here.stream().filter(l -> !l.offMarket).count();
        int fresh = (int) here.stream()
                .filter(l -> !l.offMarket && l.firstSeen != null && l.firstSeen.isAfter(w.createdAt)).count();
        return new WatchView(w.id, w.address, w.neighborhood, w.borough, w.notes, w.createdAt,
                here.stream().anyMatch(l -> l.stabilized), record, safety, onMarket, fresh, units);
    }

    /** BINs ending in 000000 are placeholders for lots without an assigned building. */
    static String realBin(String bin) {
        return bin == null || bin.isBlank() || bin.endsWith("000000") ? null : bin.trim();
    }
}
