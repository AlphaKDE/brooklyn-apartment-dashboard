package dev.alphakde.aptdash.service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

/**
 * Estimates door-to-door AM commute to the office from any point in NYC, using the precomputed
 * station table in station_times.csv (see StationTimesBuilder).
 */
@Service
public class CommuteService {
    static final double ACCESS_RADIUS_M = 1_200;

    public record Station(String id, String name, double lat, double lon, String routes, double minutes) {}

    public record Commute(double minutes, String via) {}

    private final List<Station> stations;

    public CommuteService() {
        this(new ClassPathResource("station_times.csv"));
    }

    CommuteService(ClassPathResource csv) {
        try (InputStream in = csv.getInputStream()) {
            this.stations = load(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static List<Station> load(InputStream in) throws IOException {
        List<Station> out = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            r.readLine(); // header: station_id,name,lat,lon,routes,minutes
            for (String line; (line = r.readLine()) != null; ) {
                String[] f = splitCsv(line);
                out.add(new Station(f[0], f[1], Double.parseDouble(f[2]), Double.parseDouble(f[3]), f[4],
                        Double.parseDouble(f[5])));
            }
        }
        return List.copyOf(out);
    }

    /** Minimal CSV split that handles quoted names containing commas. */
    static String[] splitCsv(String line) {
        List<String> parts = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean quoted = false;
        for (char c : line.toCharArray()) {
            if (c == '"') {
                quoted = !quoted;
            } else if (c == ',' && !quoted) {
                parts.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        parts.add(cur.toString());
        return parts.toArray(String[]::new);
    }

    public List<Station> stations() {
        return stations;
    }

    /** Best of walking straight to the office or walking to a nearby station and riding. Null if far from transit. */
    public Commute estimate(double lat, double lon) {
        double best = Geo.walkMinutes(lat, lon, Geo.OFFICE_LAT, Geo.OFFICE_LON);
        String via = "walk";
        for (Station s : stations) {
            if (Geo.haversineMeters(lat, lon, s.lat(), s.lon()) > ACCESS_RADIUS_M) {
                continue;
            }
            double total = Geo.walkMinutes(lat, lon, s.lat(), s.lon()) + s.minutes();
            if (total < best) {
                best = total;
                via = s.name() + " (" + s.routes() + ")";
            }
        }
        if (via.equals("walk") && best > 60) {
            return null;
        }
        return new Commute(Math.round(best * 10) / 10.0, via);
    }

    public static String tier(Double minutes) {
        if (minutes == null) return "?";
        if (minutes < 30) return "A";
        if (minutes <= 40) return "B";
        if (minutes <= 45) return "C";
        return "out";
    }
}
