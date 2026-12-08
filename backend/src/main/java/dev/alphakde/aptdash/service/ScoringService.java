package dev.alphakde.aptdash.service;

import dev.alphakde.aptdash.domain.Listing;
import dev.alphakde.aptdash.domain.SearchSettings;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * Hard filters and the 0-100 score from the targets doc. Points: price 35, commute 25, gym 10,
 * luxury 10, stabilized/lottery 10, no-fee/concession 10, bathrooms 10 (see {@link #bathPoints}),
 * capped at 100, minus up to 10 for the building's NYC maintenance record (see {@link #building})
 * and up to the user's crime weight for violent crime nearby (see {@link #safety}).
 */
@Service
public class ScoringService {

    public record Result(boolean passes, double score, Double share, List<String> reasons, List<String> flags,
                         Building building, Safety safety) {}

    /**
     * Violent crime within 400 m, ranked against the user's other listing locations.
     * level: "low" (bottom third), "average", "high" (top third) or "unknown" (not checked, or
     * too few checked listings to compare). percentile: share of other locations with less.
     */
    public record Safety(String level, Integer percentile, int penalty, List<String> notes) {}

    static final int MIN_TO_RANK = 5;

    /** Violent-crime counts of every checked location (each building once), sorted, for {@link #safety}. */
    public static int[] crimeRanks(List<Listing> all) {
        java.util.Map<String, Integer> byPlace = new java.util.HashMap<>();
        for (Listing l : all) {
            if (l.crimeViolent != null && l.lat != null && l.lon != null) {
                byPlace.put(String.format(java.util.Locale.ROOT, "%.4f,%.4f", l.lat, l.lon), l.crimeViolent);
            }
        }
        return byPlace.values().stream().mapToInt(Integer::intValue).sorted().toArray();
    }

    /**
     * Penalty: none at or below the median location, rising linearly to {@code weight} points for
     * the most violent spot among the user's listings.
     */
    public static Safety safety(Listing l, int[] ranks, int weight) {
        if (l.crimeCheckedAt == null || l.crimeViolent == null) {
            return new Safety("unknown", null, 0, List.of("Nearby crime not checked yet"));
        }
        List<String> notes = new ArrayList<>();
        notes.add(String.format("%d violent crimes and %d felonies reported within %d m in the latest 12 months of NYPD data",
                l.crimeViolent, nz(l.crimeFelonies), CrimeService.RADIUS_M));
        if (l.crimeShootings != null && l.crimeShootings > 0) {
            notes.add(l.crimeShootings + (l.crimeShootings == 1 ? " shooting" : " shootings") + " within " + CrimeService.RADIUS_M + " m");
        }
        if (ranks == null || ranks.length < MIN_TO_RANK) return new Safety("unknown", null, 0, notes);
        int below = 0, same = 0;
        for (int v : ranks) {
            if (v < l.crimeViolent) below++;
            else if (v == l.crimeViolent) same++;
        }
        int pct = (int) Math.round(100.0 * (below + Math.max(0, same - 1) / 2.0) / Math.max(1, ranks.length - 1));
        pct = Math.max(0, Math.min(100, pct));
        notes.add("More violent crime nearby than " + pct + "% of your listings' locations");
        String level = pct < 34 ? "low" : pct < 67 ? "average" : "high";
        int penalty = (int) Math.round(Math.max(0, Math.min(10, weight)) * Math.max(0, pct - 50) / 50.0);
        return new Safety(level, pct, penalty, notes);
    }

    /** level: "ok", "watch" (1-4 points off), "bad" (5+ off) or "unknown" (not checked yet). */
    public record Building(String level, int penalty, List<String> notes, String hpdUrl) {}

    /**
     * Penalty from the building's record, scaled to its size so a 400-unit tower isn't judged like
     * a walk-up. Hazards: 2.5 points per open Class C violation per 10 apartments, at most 5.
     * Complaints: 1 point per 4 HPD complaints per 10 apartments in the last year (heat and hot
     * water count double), at most 5.
     */
    public static Building building(Listing l) {
        if (l.buildingCheckedAt == null) return new Building("unknown", 0, List.of("Not checked yet"), null);
        double units = l.buildingUnits == null || l.buildingUnits < 1 ? 10 : l.buildingUnits;
        int classC = l.openClassC == null ? 0 : l.openClassC;
        int complaints = l.complaints12m == null ? 0 : l.complaints12m;
        int heat = l.heatComplaints12m == null ? 0 : l.heatComplaints12m;
        int hazard = (int) Math.min(5, Math.round(classC * 10 / units * 2.5));
        int upkeep = (int) Math.min(5, Math.round((complaints + heat) * 10 / units / 4));
        int penalty = hazard + upkeep;

        List<String> notes = new ArrayList<>();
        if (l.hpdBuildingId == null) {
            notes.add("No HPD record (often a new or small building)");
        } else {
            if (l.buildingUnits != null) notes.add(l.buildingUnits + " apartments");
            notes.add(String.format("%d open violations, %d hazardous (Class C)", nz(l.openViolations), classC));
            notes.add(String.format("%d HPD complaints in 12 months, %d heat/hot water", complaints, heat));
        }
        if (l.noise311 != null && l.noise311 > 0) notes.add(l.noise311 + " noise complaints to 311 in 12 months");
        String level = penalty >= 5 ? "bad" : penalty > 0 ? "watch" : "ok";
        String url = l.hpdBuildingId == null ? null : BuildingRecordService.HPD_ONLINE + l.hpdBuildingId;
        return new Building(level, penalty, notes, url);
    }

    private static int nz(Integer i) {
        return i == null ? 0 : i;
    }

    /** Your share of the rent: split evenly when there are 2+ bedrooms. */
    public static Double yourShare(Integer price, Double beds) {
        if (price == null) return null;
        if (beds != null && beds >= 2) return price / Math.floor(beds);
        return price.doubleValue();
    }

    /** 1.0 at or better than fullAt, 0.0 at or worse than zeroAt, linear in between. */
    static double linear(double value, double fullAt, double zeroAt) {
        if (value <= fullAt) return 1.0;
        if (value >= zeroAt) return 0.0;
        return (zeroAt - value) / (zeroAt - fullAt);
    }

    static final int BATH_POINTS = 10;

    /**
     * Sharing is much better with a bathroom each: full points when a 2+ bedroom has a bathroom per
     * bedroom, half for an extra half bath (1.5), none for a single bathroom. Solo units aren't affected.
     */
    static double bathPoints(Double beds, Double baths) {
        if (beds == null || beds < 2 || baths == null) return 0;
        if (baths >= Math.floor(beds)) return BATH_POINTS;
        if (baths > 1) return BATH_POINTS / 2.0;
        return 0;
    }

    private static boolean yes(Boolean b) {
        return Boolean.TRUE.equals(b);
    }

    public Result score(Listing l, SearchSettings s) {
        return score(l, s, null);
    }

    /** ranks: from {@link #crimeRanks}; null skips the crime comparison. */
    public Result score(Listing l, SearchSettings s, int[] ranks) {
        List<String> reasons = new ArrayList<>();
        List<String> flags = new ArrayList<>();
        Double share = yourShare(l.price, l.beds);
        boolean solo = l.beds == null || l.beds < 2;
        int cap = solo ? s.maxSoloRent : s.maxShare;
        int ideal = Math.min(s.idealShare, cap);

        if (l.offMarket) reasons.add("off the market (rented or de-listed)");
        if (share == null) {
            reasons.add("no price");
        } else if (share > cap) {
            reasons.add(String.format("share $%,.0f over $%,d", share, cap));
        }

        if (l.commuteMin == null) {
            flags.add("commute unknown");
        } else if (l.commuteMin > s.maxCommuteMin) {
            reasons.add(String.format("commute %.0f min over %.0f", l.commuteMin, s.maxCommuteMin));
        }

        List<String> boroughs = s.boroughList();
        if (IngestService.NOT_IN_NYC.equals(l.borough)) {
            reasons.add("address not found in NYC (outside the city, or a typo)");
        } else if (!boroughs.isEmpty() && l.borough != null && !l.borough.isBlank() && !boroughs.contains(l.borough.trim())) {
            reasons.add(l.borough + " not in " + String.join(", ", boroughs));
        }

        if (s.requireWasherDryer) {
            if (Boolean.FALSE.equals(l.washerDryer) && l.wdConfirmed) {
                reasons.add("no in-unit washer/dryer");
            } else if (!yes(l.washerDryer)) {
                flags.add("confirm washer/dryer");
            }
        }

        double pts = 0;
        if (share != null) pts += 35 * linear(share, ideal, cap + 1);
        if (l.commuteMin != null) pts += 25 * linear(l.commuteMin, s.fullCommutePointsMin, s.maxCommuteMin + 1);
        if (yes(l.gym)) pts += 10;
        int lux = (yes(l.doorman) ? 1 : 0) + (yes(l.newDev) ? 1 : 0) + (yes(l.roof) ? 1 : 0);
        pts += Math.min(lux, 2) * 5;
        if (l.stabilized || l.lottery) pts += 10;
        if (yes(l.noFee) || yes(l.concession)) pts += 10;
        pts += bathPoints(l.beds, l.baths);
        pts = Math.min(100, pts);
        Building b = building(l);
        Safety safe = safety(l, ranks, s.crimeWeight);
        pts = Math.max(0, pts - b.penalty() - safe.penalty());

        return new Result(reasons.isEmpty(), Math.round(pts * 10) / 10.0, share, reasons, flags, b, safe);
    }
}
