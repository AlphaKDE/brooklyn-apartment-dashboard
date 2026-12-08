package dev.alphakde.aptdash.service;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Reported crime near a location, from NYPD data on NYC Open Data, over the latest 12 months
 * published (the city posts it quarterly):
 * <ul>
 *   <li>Complaints, current year (5uac-w243) and historic (qgea-i56i): felonies by offense</li>
 *   <li>Shootings (5ucz-vwe8)</li>
 * </ul>
 * Only felonies count: misdemeanors and violations mostly track foot traffic. "Violent" is
 * murder, rape, robbery and felony assault. Shootings are reported alongside (they are already
 * counted among those complaints).
 */
@Service
public class CrimeService {
    public static final int RADIUS_M = 400; // about a 5-minute walk
    static final String YTD = "5uac-w243", HISTORIC = "qgea-i56i", SHOOTINGS = "5ucz-vwe8";
    static final Set<String> VIOLENT = Set.of("MURDER & NON-NEGL. MANSLAUGHTER", "RAPE", "ROBBERY", "FELONY ASSAULT");

    public record Counts(int violent, int felonies, int shootings) {}

    private final BuildingRecordService city; // shares its retrying Open Data client
    private final boolean enabled;

    public CrimeService(BuildingRecordService city, @Value("${aptdash.crime.enabled:true}") boolean enabled) {
        this.city = city;
        this.enabled = enabled;
    }

    public boolean enabled() {
        return enabled;
    }

    private final Map<String, Map.Entry<LocalDate, Counts>> cache = new ConcurrentHashMap<>();
    private volatile Map.Entry<LocalDate, LocalDate> latest; // checked-on day -> newest data day

    /** Units in one building share a location: look each spot up once per day. */
    public Counts fetch(double lat, double lon, LocalDate today) {
        String key = String.format(Locale.ROOT, "%.4f,%.4f", lat, lon);
        var hit = cache.get(key);
        if (hit != null && hit.getKey().equals(today)) return hit.getValue();
        Counts c = lookup(lat, lon, dataThrough(today));
        cache.put(key, Map.entry(today, c));
        return c;
    }

    /** The newest day the city has published. */
    LocalDate dataThrough(LocalDate today) {
        var l = latest;
        if (l != null && l.getKey().equals(today)) return l.getValue();
        LocalDate newest = null;
        for (String dataset : List.of(YTD, HISTORIC)) {
            var rows = city.get(dataset, params("$select", "max(rpt_dt) as latest"));
            Object v = rows.isEmpty() ? null : rows.getFirst().get("latest");
            if (v != null) {
                newest = LocalDate.parse(v.toString().substring(0, 10));
                break;
            }
        }
        if (newest == null) throw new IllegalStateException("no NYPD complaint data published");
        latest = Map.entry(today, newest);
        return newest;
    }

    Counts lookup(double lat, double lon, LocalDate through) {
        LocalDate from = through.minusYears(1).plusDays(1);
        String where = String.format(Locale.ROOT, "within_circle(lat_lon, %.6f, %.6f, %d) AND law_cat_cd = 'FELONY'"
                + " AND cmplnt_fr_dt >= '%sT00:00:00' AND cmplnt_fr_dt <= '%sT23:59:59'", lat, lon, RADIUS_M, from, through);
        int violent = 0, felonies = 0;
        // The current-year set holds reports from this year; earlier months of the window are in the historic set.
        List<String> sets = from.getYear() < through.getYear() ? List.of(YTD, HISTORIC) : List.of(YTD);
        for (String dataset : sets) {
            for (var row : city.get(dataset, params("$select", "ofns_desc, count(*) as n", "$where", where, "$group", "ofns_desc"))) {
                int n = Integer.parseInt(String.valueOf(row.get("n")));
                felonies += n;
                if (VIOLENT.contains(String.valueOf(row.get("ofns_desc")))) violent += n;
            }
        }

        // Shootings: a box query, then the exact distance (its coordinates are plain numbers).
        double dLat = RADIUS_M / 111_320.0, dLon = dLat / Math.cos(Math.toRadians(lat));
        String box = String.format(Locale.ROOT, "occur_date >= '%sT00:00:00' AND occur_date <= '%sT23:59:59'"
                        + " AND latitude between %.6f and %.6f AND longitude between %.6f and %.6f",
                from, through, lat - dLat, lat + dLat, lon - dLon, lon + dLon);
        int shootings = (int) city.get(SHOOTINGS, params("$select", "latitude,longitude", "$where", box)).stream()
                .filter(r -> Geo.haversineMeters(lat, lon, d(r.get("latitude")), d(r.get("longitude"))) <= RADIUS_M)
                .count();
        return new Counts(violent, felonies, shootings);
    }

    private static double d(Object o) {
        return o == null ? Double.NaN : Double.parseDouble(o.toString());
    }

    private static Map<String, String> params(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        m.put("$limit", "5000");
        return m;
    }
}
