package dev.alphakde.aptdash.service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

/**
 * Open Housing Connect lotteries from NYC Open Data ("Advertised Lotteries on Housing Connect by
 * Lottery", dataset vy5i-a666), with income eligibility.
 */
@Service
public class LotteryService {
    static final String DATASET_URL = "https://data.cityofnewyork.us/resource/vy5i-a666.json";
    static final String DETAILS_URL = "https://housingconnect.nyc.gov/PublicWeb/details/";

    /** 2026 NYC 100% AMI by household size (HPD). Update yearly. */
    static final Map<Integer, Integer> AMI_100 = Map.of(1, 118_800, 2, 135_700);

    /** HPD income categories with their upper bound as % of AMI, in order. */
    static final List<Map.Entry<String, Integer>> AMI_CATEGORIES = List.of(
            Map.entry("ext_low", 30), Map.entry("very_low", 50), Map.entry("low", 80),
            Map.entry("moderate", 120), Map.entry("middle", 165), Map.entry("above", Integer.MAX_VALUE));

    public record Lottery(String lotteryId, String name, String borough, String postcode, String status,
                          String deadline, int units, int studios, int oneBeds, String yourBand,
                          Integer unitsInYourBand, Boolean eligible, Double lat, Double lon, String url) {}

    private final RestClient http;

    public LotteryService(RestClient.Builder builder) {
        this.http = builder.build();
    }

    public List<Map<String, Object>> fetchOpen(LocalDate today) {
        String where = "lottery_end_date >= '" + today + "'";
        List<Map<String, Object>> rows = http.get()
                .uri(DATASET_URL + "?$limit={limit}&$where={where}", 5000, where)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
        return rows == null ? List.of() : rows;
    }

    public static double amiPercent(int income, int householdSize) {
        int base = AMI_100.getOrDefault(householdSize, AMI_100.get(2));
        return 100.0 * income / base;
    }

    public static String amiCategory(int income, int householdSize) {
        double pct = amiPercent(income, householdSize);
        for (var c : AMI_CATEGORIES) {
            if (pct <= c.getValue()) return c.getKey();
        }
        return "above";
    }

    private static double num(Object v) {
        if (v == null) return 0;
        try {
            return Double.parseDouble(v.toString());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String str(Object v) {
        return v == null ? "" : v.toString().trim();
    }

    /** Adds eligibility, link and unit-mix fields; keeps only the wanted boroughs. Eligible first, then by deadline. */
    public static List<Lottery> annotate(List<Map<String, Object>> rows, Integer income, int householdSize,
                                         List<String> boroughs) {
        String cat = income == null ? null : amiCategory(income, householdSize);
        Set<String> wanted = boroughs == null || boroughs.isEmpty() ? null
                : boroughs.stream().map(b -> b.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        List<Lottery> out = new ArrayList<>();
        for (var r : rows) {
            String borough = str(r.get("borough"));
            if (wanted != null && !wanted.contains(borough.toLowerCase(Locale.ROOT))) continue;
            Integer inBand = cat == null ? null : (int) num(r.get("applied_income_ami_" + cat));
            String deadline = str(r.get("lottery_end_date"));
            double lat = num(r.get("latitude")), lon = num(r.get("longitude"));
            out.add(new Lottery(
                    str(r.get("lottery_id")), str(r.get("lottery_name")), borough, str(r.get("postcode")),
                    str(r.get("lottery_status")), deadline.length() >= 10 ? deadline.substring(0, 10) : deadline,
                    (int) num(r.get("unit_count")), (int) num(r.get("unit_distribution_studio")),
                    (int) num(r.get("unit_distribution_1bed")), cat, inBand,
                    inBand == null ? null : inBand > 0, lat == 0 ? null : lat, lon == 0 ? null : lon,
                    DETAILS_URL + str(r.get("lottery_id"))));
        }
        out.sort(Comparator.comparing((Lottery l) -> Boolean.FALSE.equals(l.eligible()))
                .thenComparing(Lottery::deadline));
        return out;
    }
}
