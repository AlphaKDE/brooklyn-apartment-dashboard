package dev.alphakde.aptdash.service;

import dev.alphakde.aptdash.domain.Listing;
import dev.alphakde.aptdash.domain.SearchSettings;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * Hard filters and the 0-100 score from the targets doc. Points: price 35, commute 25, gym 10,
 * luxury 10, stabilized/lottery 10, no-fee/concession 10.
 */
@Service
public class ScoringService {

    public record Result(boolean passes, double score, Double share, List<String> reasons, List<String> flags) {}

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

    private static boolean yes(Boolean b) {
        return Boolean.TRUE.equals(b);
    }

    public Result score(Listing l, SearchSettings s) {
        List<String> reasons = new ArrayList<>();
        List<String> flags = new ArrayList<>();
        Double share = yourShare(l.price, l.beds);
        boolean solo = l.beds == null || l.beds < 2;
        int cap = solo ? s.maxSoloRent : s.maxShare;
        int ideal = Math.min(s.idealShare, cap);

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
        if (!boroughs.isEmpty() && l.borough != null && !l.borough.isBlank() && !boroughs.contains(l.borough.trim())) {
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

        return new Result(reasons.isEmpty(), Math.round(pts * 10) / 10.0, share, reasons, flags);
    }
}
