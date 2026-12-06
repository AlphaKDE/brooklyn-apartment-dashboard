package dev.alphakde.aptdash.service;

import dev.alphakde.aptdash.domain.Listing;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * A building's maintenance record from NYC Open Data, keyed by BIN / BBL:
 * <ul>
 *   <li>HPD buildings (kj4p-ruqc): HPD building id and number of apartments</li>
 *   <li>HPD violations (wvxf-dwi5): open violations; Class C is "immediately hazardous"</li>
 *   <li>HPD complaints (ygpa-z7cr): last 12 months, heat/hot water counted separately</li>
 *   <li>311 requests (erm2-nwe9): last 12 months of noise complaints (HPD ones are already above)</li>
 * </ul>
 * Queries stay simple filters: the API times out on aggregates over these large sets.
 */
@Service
public class BuildingRecordService {
    static final String BASE = "https://data.cityofnewyork.us/resource/";
    static final int ATTEMPTS = 4;
    static final long BACKOFF_MS = 1500;
    public static final String HPD_ONLINE = "https://hpdonline.nyc.gov/hpdonline/building/";

    public record Record(String hpdBuildingId, Integer units, Integer openViolations, Integer openClassC,
                         Integer complaints12m, Integer heatComplaints12m, int noise311) {}

    private final RestClient http;

    public BuildingRecordService(RestClient.Builder builder) {
        var timeouts = new SimpleClientHttpRequestFactory();
        timeouts.setConnectTimeout(Duration.ofSeconds(10));
        timeouts.setReadTimeout(Duration.ofSeconds(45));
        this.http = builder.requestFactory(timeouts).build();
    }

    public void apply(Listing l, Record r) {
        l.hpdBuildingId = r.hpdBuildingId();
        l.buildingUnits = r.units();
        l.openViolations = r.openViolations();
        l.openClassC = r.openClassC();
        l.complaints12m = r.complaints12m();
        l.heatComplaints12m = r.heatComplaints12m();
        l.noise311 = r.noise311();
        l.buildingCheckedAt = Instant.now();
    }

    /** Units in one building share a record: fetch each building once per day. */
    private final Map<String, Map.Entry<LocalDate, Record>> cache = new ConcurrentHashMap<>();

    public Record fetch(String bin, String bbl, LocalDate today) {
        String key = bin + "|" + bbl;
        var hit = cache.get(key);
        if (hit != null && hit.getKey().equals(today)) return hit.getValue();
        Record r = lookup(bin, bbl, today);
        cache.put(key, Map.entry(today, r));
        return r;
    }

    Record lookup(String bin, String bbl, LocalDate today) {
        String since = today.minusYears(1) + "T00:00:00";
        Map<String, Object> hpd = hpdBuilding(bin, bbl);
        String id = hpd == null ? null : str(hpd.get("buildingid"));
        Integer units = hpd == null ? null : num(hpd.get("legalclassa")) + num(hpd.get("legalclassb"));

        Integer open = null, classC = null, complaints = null, heat = null;
        if (id != null) {
            var violations = get("wvxf-dwi5", params("buildingid", id, "violationstatus", "Open", "$select", "class"));
            open = violations.size();
            classC = (int) violations.stream().filter(v -> "C".equals(v.get("class"))).count();

            var problems = get("ygpa-z7cr", params("building_id", id, "$where", "received_date > '" + since + "'",
                    "$select", "complaint_id,major_category"));
            Set<Object> all = new HashSet<>(), heatIds = new HashSet<>();
            for (var p : problems) {
                all.add(p.get("complaint_id"));
                if ("HEAT/HOT WATER".equals(p.get("major_category"))) heatIds.add(p.get("complaint_id"));
            }
            complaints = all.size();
            heat = heatIds.size();
        }

        int noise = 0;
        if (bbl != null) {
            var requests = get("erm2-nwe9", params("bbl", bbl, "$where", "created_date > '" + since + "'",
                    "$select", "agency,complaint_type"));
            noise = (int) requests.stream()
                    .filter(r -> !"HPD".equals(r.get("agency")))
                    .filter(r -> str(r.get("complaint_type")) != null && str(r.get("complaint_type")).startsWith("Noise"))
                    .count();
        }
        return new Record(id, units, open, classC, complaints, heat, noise);
    }

    /** The HPD building for this BIN; failing that, the biggest one on the tax lot. */
    private Map<String, Object> hpdBuilding(String bin, String bbl) {
        List<Map<String, Object>> rows = List.of();
        if (bin != null && !bin.endsWith("000000")) rows = get("kj4p-ruqc", params("bin", bin));
        if (rows.isEmpty() && bbl != null && bbl.length() == 10) {
            rows = get("kj4p-ruqc", params("boroid", bbl.substring(0, 1),
                    "block", String.valueOf(Integer.parseInt(bbl.substring(1, 6))),
                    "lot", String.valueOf(Integer.parseInt(bbl.substring(6)))));
        }
        return rows.stream().max(Comparator.comparingInt(r -> num(r.get("legalclassa")))).orElse(null);
    }

    private static Map<String, String> params(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        m.put("$limit", "5000");
        return m;
    }

    List<Map<String, Object>> get(String dataset, Map<String, String> params) {
        StringBuilder uri = new StringBuilder(BASE).append(dataset).append(".json?");
        Map<String, Object> vars = new LinkedHashMap<>();
        int i = 0;
        for (var e : params.entrySet()) {
            uri.append(e.getKey()).append("={v").append(i).append("}&");
            vars.put("v" + i++, e.getValue());
        }
        // The city's API often answers "service unavailable" for a moment: retry with backoff.
        for (int attempt = 1; ; attempt++) {
            try {
                List<Map<String, Object>> rows = http.get().uri(uri.toString(), vars).retrieve()
                        .body(new ParameterizedTypeReference<>() {});
                return rows == null ? List.of() : rows;
            } catch (RestClientException e) {
                if (attempt == ATTEMPTS) throw e;
                try {
                    Thread.sleep(BACKOFF_MS * attempt);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }

    private static String str(Object o) {
        return o == null ? null : o.toString();
    }

    private static int num(Object o) {
        try {
            return o == null ? 0 : Integer.parseInt(o.toString().trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
