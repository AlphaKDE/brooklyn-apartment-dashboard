package dev.alphakde.aptdash.tools;

import dev.alphakde.aptdash.service.Geo;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.function.Consumer;
import java.util.zip.ZipFile;

/**
 * Precomputes weekday AM-peak subway travel time from every station to the office.
 *
 * <pre>
 * curl -o /tmp/gtfs.zip https://rrgtfsfeeds.s3.amazonaws.com/gtfs_subway.zip
 * mvn -q compile exec:java -Dexec.mainClass=dev.alphakde.aptdash.tools.StationTimesBuilder \
 *     -Dexec.args="/tmp/gtfs.zip src/main/resources/station_times.csv"
 * </pre>
 *
 * Model (reverse multi-source Dijkstra): a "station" state is standing in a station complex; a
 * "ride" state is sitting on a train of a route. Boarding costs half the route's AM headway,
 * riding uses the median scheduled time between consecutive stops, transfers between complexes use
 * transfers.txt, and egress is the walk from a station within 1 km to the office.
 */
public final class StationTimesBuilder {
    static final int AM_START = 7 * 3600, AM_END = 10 * 3600;
    static final double EGRESS_RADIUS_M = 1000;

    record StationInfo(String name, double lat, double lon) {}

    record StopTime(int seq, String station, int arr, int dep) {}

    record Row(String id, String name, double lat, double lon, String routes, double minutes) {}

    private record Node(double dist, String kind, String station, String route) {}

    private StationTimesBuilder() {}

    static int secs(String t) {
        String[] p = t.split(":");
        return Integer.parseInt(p[0]) * 3600 + Integer.parseInt(p[1]) * 60 + Integer.parseInt(p[2]);
    }

    static void readCsv(ZipFile z, String name, Consumer<Map<String, String>> each) throws IOException {
        try (var r = new BufferedReader(new InputStreamReader(z.getInputStream(z.getEntry(name)), StandardCharsets.UTF_8))) {
            String[] header = r.readLine().replace("﻿", "").split(",", -1);
            for (String line; (line = r.readLine()) != null; ) {
                String[] f = splitCsv(line);
                Map<String, String> row = new HashMap<>();
                for (int i = 0; i < header.length && i < f.length; i++) row.put(header[i], f[i]);
                each.accept(row);
            }
        }
    }

    static String[] splitCsv(String line) {
        List<String> parts = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean quoted = false;
        for (char c : line.toCharArray()) {
            if (c == '"') quoted = !quoted;
            else if (c == ',' && !quoted) {
                parts.add(cur.toString());
                cur.setLength(0);
            } else cur.append(c);
        }
        parts.add(cur.toString());
        return parts.toArray(String[]::new);
    }

    static double median(List<Integer> xs) {
        List<Integer> s = new ArrayList<>(xs);
        Collections.sort(s);
        int n = s.size();
        return n % 2 == 1 ? s.get(n / 2) : (s.get(n / 2 - 1) + s.get(n / 2)) / 2.0;
    }

    public static List<Row> build(Path gtfsZip) throws IOException {
        try (ZipFile z = new ZipFile(gtfsZip.toFile())) {
            Map<String, StationInfo> stations = new LinkedHashMap<>();
            Map<String, String> parent = new HashMap<>();
            readCsv(z, "stops.txt", s -> {
                if ("1".equals(s.get("location_type"))) {
                    stations.put(s.get("stop_id"), new StationInfo(s.get("stop_name"),
                            Double.parseDouble(s.get("stop_lat")), Double.parseDouble(s.get("stop_lon"))));
                }
                String p = s.getOrDefault("parent_station", "");
                parent.put(s.get("stop_id"), p.isEmpty() ? s.get("stop_id") : p);
            });

            Set<String> weekday = new HashSet<>();
            readCsv(z, "calendar.txt", c -> {
                if ("1".equals(c.get("monday"))) weekday.add(c.get("service_id"));
            });
            Map<String, String[]> tripRoute = new HashMap<>(); // trip -> {route, direction}
            readCsv(z, "trips.txt", t -> {
                if (weekday.contains(t.get("service_id"))) {
                    tripRoute.put(t.get("trip_id"), new String[] {t.get("route_id"), t.get("direction_id")});
                }
            });

            Map<String, List<StopTime>> byTrip = new HashMap<>();
            readCsv(z, "stop_times.txt", st -> {
                if (tripRoute.containsKey(st.get("trip_id"))) {
                    byTrip.computeIfAbsent(st.get("trip_id"), k -> new ArrayList<>()).add(new StopTime(
                            Integer.parseInt(st.get("stop_sequence")), parent.get(st.get("stop_id")),
                            secs(st.get("arrival_time")), secs(st.get("departure_time"))));
                }
            });

            Map<String, List<Integer>> edgeSamples = new HashMap<>(); // route|from|to -> secs
            Map<String, Integer> tripsPerDir = new HashMap<>();
            for (var e : byTrip.entrySet()) {
                List<StopTime> stops = e.getValue();
                stops.sort((a, b) -> Integer.compare(a.seq(), b.seq()));
                int start = stops.getFirst().dep();
                if (start < AM_START || start >= AM_END) continue;
                String[] rd = tripRoute.get(e.getKey());
                tripsPerDir.merge(rd[0] + "|" + rd[1], 1, Integer::sum);
                for (int i = 0; i + 1 < stops.size(); i++) {
                    StopTime a = stops.get(i), b = stops.get(i + 1);
                    if (!a.station().equals(b.station())) {
                        edgeSamples.computeIfAbsent(rd[0] + "|" + a.station() + "|" + b.station(), k -> new ArrayList<>())
                                .add(Math.max(b.arr() - a.dep(), 30));
                    }
                }
            }

            double windowMin = (AM_END - AM_START) / 60.0;
            Map<String, Double> wait = new HashMap<>();
            tripsPerDir.forEach((k, n) -> {
                String route = k.split("\\|")[0];
                double w = Math.min(Math.max(windowMin / n / 2, 1.5), 10.0);
                wait.merge(route, w, Math::min);
            });

            Map<String, List<Object[]>> rideIn = new HashMap<>(); // to|route -> [(from, minutes)]
            Map<String, Set<String>> routesAt = new HashMap<>();
            edgeSamples.forEach((k, samples) -> {
                String[] p = k.split("\\|");
                rideIn.computeIfAbsent(p[2] + "|" + p[0], x -> new ArrayList<>())
                        .add(new Object[] {p[1], median(samples) / 60.0});
                routesAt.computeIfAbsent(p[1], x -> new HashSet<>()).add(p[0]);
                routesAt.computeIfAbsent(p[2], x -> new HashSet<>()).add(p[0]);
            });

            Map<String, List<Object[]>> xferIn = new HashMap<>(); // to -> [(from, minutes)]
            readCsv(z, "transfers.txt", t -> {
                String a = parent.get(t.get("from_stop_id")), b = parent.get(t.get("to_stop_id"));
                if (a != null && b != null && !a.equals(b)) {
                    String m = t.getOrDefault("min_transfer_time", "");
                    xferIn.computeIfAbsent(b, x -> new ArrayList<>())
                            .add(new Object[] {a, (m.isEmpty() ? 180 : Integer.parseInt(m)) / 60.0});
                }
            });

            Map<String, Double> dist = new HashMap<>();
            PriorityQueue<Node> heap = new PriorityQueue<>((a, b) -> Double.compare(a.dist(), b.dist()));
            stations.forEach((id, s) -> {
                if (Geo.haversineMeters(s.lat(), s.lon(), Geo.OFFICE_LAT, Geo.OFFICE_LON) <= EGRESS_RADIUS_M) {
                    heap.add(new Node(Geo.walkMinutes(s.lat(), s.lon(), Geo.OFFICE_LAT, Geo.OFFICE_LON), "S", id, null));
                }
            });
            while (!heap.isEmpty()) {
                Node n = heap.poll();
                String key = n.kind() + "|" + n.station() + "|" + n.route();
                if (dist.containsKey(key)) continue;
                dist.put(key, n.dist());
                if (n.kind().equals("S")) {
                    for (String r : routesAt.getOrDefault(n.station(), Set.of())) {
                        heap.add(new Node(n.dist(), "R", n.station(), r)); // alight here
                    }
                    for (Object[] x : xferIn.getOrDefault(n.station(), List.of())) {
                        heap.add(new Node(n.dist() + (double) x[1], "S", (String) x[0], null));
                    }
                } else {
                    heap.add(new Node(n.dist() + wait.getOrDefault(n.route(), 5.0), "S", n.station(), null)); // board
                    for (Object[] x : rideIn.getOrDefault(n.station() + "|" + n.route(), List.of())) {
                        heap.add(new Node(n.dist() + (double) x[1], "R", (String) x[0], n.route()));
                    }
                }
            }

            List<Row> rows = new ArrayList<>();
            stations.forEach((id, s) -> {
                Double d = dist.get("S|" + id + "|null");
                if (d != null) {
                    String routes = String.join(" ", routesAt.getOrDefault(id, Set.of()).stream().sorted().toList());
                    rows.add(new Row(id, s.name(), s.lat(), s.lon(), routes, Math.round(d * 10) / 10.0));
                }
            });
            rows.sort((a, b) -> Double.compare(a.minutes(), b.minutes()));
            return rows;
        }
    }

    public static void main(String[] args) throws IOException {
        List<Row> rows = build(Path.of(args[0]));
        try (PrintWriter w = new PrintWriter(Files.newBufferedWriter(Path.of(args[1])))) {
            w.println("station_id,name,lat,lon,routes,minutes");
            for (Row r : rows) {
                String name = r.name().contains(",") ? "\"" + r.name() + "\"" : r.name();
                w.printf("%s,%s,%s,%s,%s,%s%n", r.id(), name, r.lat(), r.lon(), r.routes(), r.minutes());
            }
        }
        System.out.println("wrote " + rows.size() + " stations to " + args[1]);
    }
}
