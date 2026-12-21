package dev.alphakde.aptdash.service;

import dev.alphakde.aptdash.domain.SearchSettings;
import dev.alphakde.aptdash.domain.SearchSettingsRepository;
import dev.alphakde.aptdash.service.ListingEmailParser.ParsedListing;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

/**
 * Zillow rentals through the "Zillow" API on RapidAPI (zillow192, GET /search): finds listings that
 * Zillow never emails, i.e. those listed before the saved search existed. Off unless
 * {@code aptdash.zillow.rapidapi-key} is set. Searches the map box {@code aptdash.zillow.box} (the area
 * with a short enough commute: one request for all of it), or without a box the sidebar's boroughs,
 * or {@code aptdash.zillow.boroughs} when any borough is allowed. The API returns at most 205
 * results per request (5 pages), newest first, so a narrow area reaches further back in time. The free plan allows 100 requests a month, so a run is
 * one request per borough (studios to 2 beds, several pages merged), once a day, and stops when the
 * plan is nearly used up. Each size is then held to its own budget: studio/1 bed under the solo
 * rent, 2 beds under twice the max share.
 */
@Service
public class ZillowSearchService {
    private static final Logger log = LoggerFactory.getLogger(ZillowSearchService.class);
    /** First run looks back this far; later runs overlap the last one. */
    static final int FIRST_LOOKBACK_DAYS = 14;
    static final int LOOKBACK_DAYS = 3;
    /** After a failed run (say the PC just woke and the network isn't up yet), try again this soon. */
    static final Duration RETRY_AFTER_FAILURE = Duration.ofHours(1);

    public record Result(int searches, int found, int added, int updated, Integer requestsLeft) {}

    public record Status(boolean enabled, Instant lastRun, boolean lastOk, String lastMessage, Instant nextRun,
                         Instant runningSince, Integer requestsLeft, long intervalHours) {}

    record Page(List<Map<String, Object>> results, Integer requestsLeft, Instant requestsReset) {}

    private final IngestService ingest;
    private final BuildingCheckService buildingChecks;
    private final SearchSettingsRepository settings;
    private final String key;
    private final String host;
    private final int maxPages;
    private final List<String> defaultBoroughs;
    /** swlat,swlon,nelat,nelon of the commute area, or empty to search whole boroughs. */
    private final String box;
    private final int keepRequests;
    private final Duration interval;
    private final RestClient http;
    private final java.nio.file.Path stateFile;
    private final ReentrantLock lock = new ReentrantLock();

    private volatile Instant runningSince;
    private volatile Instant lastRun;
    private volatile boolean lastOk;
    private volatile String lastMessage;
    private volatile Instant lastSuccess;
    private volatile Integer requestsLeft;
    /** When the plan's monthly count resets; requestsLeft means nothing after that. */
    private volatile Instant requestsReset;

    public ZillowSearchService(IngestService ingest, BuildingCheckService buildingChecks, SearchSettingsRepository settings,
                               RestClient.Builder builder,
                               @Value("${aptdash.zillow.rapidapi-key:${RAPIDAPI_KEY:}}") String key,
                               @Value("${aptdash.zillow.rapidapi-host:zillow192.p.rapidapi.com}") String host,
                               @Value("${aptdash.zillow.max-pages:3}") int maxPages,
                               @Value("${aptdash.zillow.keep-requests:10}") int keepRequests,
                               @Value("${aptdash.zillow.interval:PT24H}") Duration interval,
                               @Value("${aptdash.zillow.state-file:./data/zillow-search.properties}") String stateFile,
                               @Value("${aptdash.zillow.boroughs:Brooklyn,Manhattan}") List<String> defaultBoroughs,
                               @Value("${aptdash.zillow.box:}") String box) {
        this.ingest = ingest;
        this.buildingChecks = buildingChecks;
        this.settings = settings;
        this.key = key == null ? "" : key.trim();
        this.host = host;
        this.maxPages = maxPages;
        this.defaultBoroughs = defaultBoroughs.stream().map(String::trim).filter(b -> !b.isEmpty()).toList();
        this.box = box == null ? "" : box.trim();
        this.keepRequests = keepRequests;
        this.interval = interval;
        var timeouts = new SimpleClientHttpRequestFactory();
        timeouts.setConnectTimeout(Duration.ofSeconds(10));
        timeouts.setReadTimeout(Duration.ofSeconds(90)); // several merged pages take a while
        this.http = builder.requestFactory(timeouts).build();
        this.stateFile = stateFile == null || stateFile.isBlank() ? null : java.nio.file.Path.of(stateFile);
        loadState();
    }

    // The last run is kept on disk: restarting the backend must not spend requests on a new search.
    private void loadState() {
        if (stateFile == null || !java.nio.file.Files.exists(stateFile)) return;
        var p = new java.util.Properties();
        try (var in = java.nio.file.Files.newInputStream(stateFile)) {
            p.load(in);
            lastRun = instant(p.getProperty("lastRun"));
            lastSuccess = instant(p.getProperty("lastSuccess"));
            lastOk = Boolean.parseBoolean(p.getProperty("lastOk"));
            lastMessage = p.getProperty("lastMessage");
            String left = p.getProperty("requestsLeft");
            requestsLeft = left == null || left.isBlank() ? null : Integer.valueOf(left);
            requestsReset = instant(p.getProperty("requestsReset"));
        } catch (java.io.IOException | RuntimeException e) {
            log.warn("Couldn't read {}: {}", stateFile, e.getMessage());
        }
    }

    private void saveState() {
        if (stateFile == null) return;
        var p = new java.util.Properties();
        if (lastRun != null) p.setProperty("lastRun", lastRun.toString());
        if (lastSuccess != null) p.setProperty("lastSuccess", lastSuccess.toString());
        p.setProperty("lastOk", String.valueOf(lastOk));
        if (lastMessage != null) p.setProperty("lastMessage", lastMessage);
        if (requestsLeft != null) p.setProperty("requestsLeft", requestsLeft.toString());
        if (requestsReset != null) p.setProperty("requestsReset", requestsReset.toString());
        try {
            if (stateFile.getParent() != null) java.nio.file.Files.createDirectories(stateFile.getParent());
            try (var out = java.nio.file.Files.newOutputStream(stateFile)) {
                p.store(out, "Zillow search state");
            }
        } catch (java.io.IOException e) {
            log.warn("Couldn't save {}: {}", stateFile, e.getMessage());
        }
    }

    private static Instant instant(String s) {
        return s == null || s.isBlank() ? null : Instant.parse(s);
    }

    /** Due when it has never run, the last run is an interval ago, or it failed an hour ago. */
    boolean due(Instant now) {
        if (lastRun == null) return true;
        Duration wait = lastOk ? interval : RETRY_AFTER_FAILURE.compareTo(interval) < 0 ? RETRY_AFTER_FAILURE : interval;
        return !lastRun.plus(wait).isAfter(now);
    }

    /** Days to search back: enough to cover the time since the last good run (the PC may have been off), 3 to 14. */
    static int lookbackDays(Instant lastSuccess, Instant now) {
        if (lastSuccess == null) return FIRST_LOOKBACK_DAYS;
        long gap = Duration.between(lastSuccess, now).toDays() + 1;
        return (int) Math.max(LOOKBACK_DAYS, Math.min(FIRST_LOOKBACK_DAYS, gap));
    }

    public boolean configured() {
        return !key.isBlank();
    }

    /** Checks hourly whether a search is due, so the daily search survives restarts without repeating. */
    @Scheduled(initialDelayString = "${aptdash.zillow.initial-delay:PT2M}", fixedDelayString = "PT1H")
    public void scheduled() {
        if (!configured() || lock.isLocked() || !due(Instant.now())) return;
        try {
            var r = run();
            log.info("Zillow search: {} searches, {} listings, {} new, {} updated, {} requests left",
                    r.searches(), r.found(), r.added(), r.updated(), r.requestsLeft());
        } catch (Exception e) {
            log.warn("Zillow search failed: {}", e.getMessage());
        }
    }

    public Result run() {
        if (!configured()) throw new IllegalStateException("Set aptdash.zillow.rapidapi-key in config/secrets.properties");
        if (!lock.tryLock()) throw new IllegalStateException("A Zillow search is already running; try again in a minute");
        runningSince = Instant.now();
        try {
            SearchSettings s = settings.findById(1L).orElseGet(SearchSettings::new);
            int days = lookbackDays(lastSuccess, Instant.now());
            List<ParsedListing> found = new ArrayList<>();
            int searches = 0;
            String stopped = null;
            for (Map<String, String> area : areas(s, defaultBoroughs, box)) {
                if (requestsLeft() != null && requestsLeft() <= keepRequests) {
                    stopped = "stopped early to keep " + keepRequests + " requests of this month's plan";
                    break;
                }
                Page page = fetch(params(area, searchFor(s), days));
                searches++;
                if (page.requestsLeft() != null) requestsLeft = page.requestsLeft();
                if (page.requestsReset() != null) requestsReset = page.requestsReset();
                found.addAll(toListings(page.results(), s.boroughList(), s.maxSoloRent, s.maxShare * 2));
            }
            var c = ingest.ingest(dedupe(found));
            buildingChecks.checkSoon();
            var r = new Result(searches, found.size(), c.added(), c.updated(), requestsLeft());
            lastSuccess = Instant.now();
            record(true, r.found() + " found: " + r.added() + " new, " + r.updated() + " updated"
                    + (stopped == null ? "" : "; " + stopped));
            return r;
        } catch (RuntimeException e) {
            record(false, e.getMessage());
            throw e;
        } finally {
            runningSince = null;
            lock.unlock();
        }
    }

    /** Requests left this month, or null when unknown or the month has reset since. */
    Integer requestsLeft() {
        if (requestsLeft == null) return null;
        if (requestsReset != null && !Instant.now().isBefore(requestsReset)) return null;
        return requestsLeft;
    }

    public Status status() {
        boolean on = configured();
        return new Status(on, lastRun, lastOk, lastMessage, on && lastRun != null ? lastRun.plus(interval) : null,
                runningSince, requestsLeft(), interval.toHours());
    }

    private void record(boolean ok, String message) {
        lastRun = Instant.now();
        lastOk = ok;
        lastMessage = message == null ? null : message.length() > 160 ? message.substring(0, 160) + "…" : message;
        saveState();
    }

    record Search(int bedsMin, int bedsMax, int maxRent) {}

    /** Studios to 2 beds, under the highest rent any of them can pass the filters at. */
    static Search searchFor(SearchSettings s) {
        return new Search(0, 2, Math.max(s.maxSoloRent, s.maxShare * 2));
    }

    /** The boroughs picked in the sidebar; with none picked (any borough), the configured search list. */
    static List<String> boroughs(SearchSettings s, List<String> fallback) {
        var list = s.boroughList();
        return list.isEmpty() ? fallback : list;
    }

    /**
     * Where to search: the map box when one is set (one request covers the whole commute area),
     * otherwise each borough by name.
     */
    static List<Map<String, String>> areas(SearchSettings s, List<String> fallback, String box) {
        if (box != null && !box.isBlank()) {
            String[] c = box.split(",");
            if (c.length != 4) throw new IllegalStateException("aptdash.zillow.box must be swlat,swlon,nelat,nelon");
            Map<String, String> a = new LinkedHashMap<>();
            a.put("swlat", c[0].trim());
            a.put("swlon", c[1].trim());
            a.put("nelat", c[2].trim());
            a.put("nelon", c[3].trim());
            return List.of(a);
        }
        return boroughs(s, fallback).stream().map(b -> Map.of("location", b + ", NY")).toList();
    }

    static Map<String, String> params(Map<String, String> area, Search q, int days) {
        Map<String, String> p = new LinkedHashMap<>(area);
        p.put("status", "for_rent");
        p.put("beds_min", String.valueOf(q.bedsMin()));
        p.put("beds_max", String.valueOf(q.bedsMax()));
        p.put("price_max", String.valueOf(q.maxRent()));
        p.put("days_on_zillow_max", String.valueOf(days));
        p.put("sort", "newest");
        return p;
    }

    Page fetch(Map<String, String> params) {
        StringBuilder uri = new StringBuilder("https://").append(host).append("/search?max_pages=").append(maxPages);
        Map<String, Object> vars = new LinkedHashMap<>();
        int i = 0;
        for (var e : params.entrySet()) {
            uri.append('&').append(e.getKey()).append("={v").append(i).append('}');
            vars.put("v" + i++, e.getValue());
        }
        ResponseEntity<Map<String, Object>> res = http.get().uri(uri.toString(), vars)
                .header("X-RapidAPI-Key", key)
                .header("X-RapidAPI-Host", host)
                .retrieve()
                .toEntity(new ParameterizedTypeReference<>() {});
        Integer left = null;
        String h = res.getHeaders().getFirst("X-RateLimit-Requests-Remaining");
        if (h != null && h.trim().matches("\\d+")) left = Integer.valueOf(h.trim());
        Object results = res.getBody() == null ? null : res.getBody().get("results");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = results instanceof List<?> l ? (List<Map<String, Object>>) l : List.of();
        return new Page(rows, left, resetAt(res.getHeaders().getFirst("X-RateLimit-Requests-Reset")));
    }

    /** The plan's reset header counts seconds from now. */
    static Instant resetAt(String seconds) {
        if (seconds == null) return null;
        try {
            return Instant.now().plusSeconds(Long.parseLong(seconds.trim()));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Same unit from two searches (or pages): keep one. */
    private static List<ParsedListing> dedupe(List<ParsedListing> all) {
        Map<String, ParsedListing> byKey = new LinkedHashMap<>();
        for (ParsedListing p : all) byKey.putIfAbsent(IngestService.matchKey(p.address()), p);
        return new ArrayList<>(byKey.values());
    }

    // ---- turning search results into listings ----

    private static final Pattern ZIP = Pattern.compile("\\b(\\d{5})(?:-\\d{4})?\\s*$");
    private static final Pattern UNIT_WORD = Pattern.compile(
            "\\s+(?:APT|UNIT|STE|SUITE|#)\\s*([A-Za-z0-9-]+)\\s*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern FLOOR = Pattern.compile("\\s+(?:FLOOR|FL)\\s*(\\d+[A-Za-z]?)\\s*$", Pattern.CASE_INSENSITIVE);

    /**
     * Units with a price and a bed count, in the chosen boroughs (by ZIP: the location search also
     * returns nearby Manhattan, Queens and Jersey City), at or under the rent cap (the API's own
     * price filter lets some through): soloMax for studios and 1 beds, sharedMax for 2+ beds.
     * Skips whole-building entries and hidden addresses.
     */
    static List<ParsedListing> toListings(List<Map<String, Object>> rows, List<String> boroughs, int soloMax, int sharedMax) {
        List<ParsedListing> out = new ArrayList<>();
        Instant now = Instant.now();
        for (Map<String, Object> r : rows) {
            Integer price = intOf(r.get("price"));
            Double beds = doubleOf(r.get("beds"));
            String full = r.get("address") == null ? null : r.get("address").toString();
            if (price == null || beds == null || full == null || full.toLowerCase(Locale.ROOT).contains("undisclosed")) continue;
            if (price > (beds >= 2 ? sharedMax : soloMax)) continue;
            String borough = boroughOfZip(full);
            if (borough == null || (!boroughs.isEmpty() && !boroughs.contains(borough))) continue;
            String address = streetAddress(full);
            if (address == null) continue;
            String url = r.get("detail_url") == null ? null : r.get("detail_url").toString();
            String raw = String.join(" | ", List.of(str(r.get("status_text")), str(r.get("broker_name")), full));
            out.add(new ParsedListing(address, price, beds, doubleOf(r.get("baths")), url, "zillow", Map.of(),
                    raw.length() > 1000 ? raw.substring(0, 1000) : raw, null, false, now));
        }
        return out;
    }

    /** "7 Dekalb, 7 Dekalb Ave APT 12S, Brooklyn, NY 11201" becomes "7 Dekalb Ave #12S". */
    static String streetAddress(String full) {
        // "[building name,] street, city, ST zip": the street is third from the end.
        String[] parts = full.split(",");
        if (parts.length < 3) return null;
        String street = parts[parts.length - 3].trim();
        if (street.isEmpty() || !Character.isDigit(street.charAt(0))) return null;
        Matcher floor = FLOOR.matcher(street);
        if (floor.find()) return street.substring(0, floor.start()) + " #FL" + floor.group(1).toUpperCase(Locale.ROOT);
        Matcher unit = UNIT_WORD.matcher(street);
        if (unit.find()) return street.substring(0, unit.start()) + " #" + unit.group(1).toUpperCase(Locale.ROOT);
        return street;
    }

    /** NYC borough from the ZIP code at the end of the address; null outside the city. */
    static String boroughOfZip(String full) {
        Matcher m = ZIP.matcher(full.trim());
        if (!m.find()) return null;
        int z = Integer.parseInt(m.group(1).substring(0, 3));
        return switch (z) {
            case 100, 101, 102 -> "Manhattan";
            case 103 -> "Staten Island";
            case 104 -> "Bronx";
            case 112 -> "Brooklyn";
            case 110, 111, 113, 114, 116 -> "Queens";
            default -> null;
        };
    }

    private static String str(Object o) {
        return o == null ? "" : o.toString();
    }

    private static Integer intOf(Object o) {
        if (o instanceof Number n) return n.intValue();
        try {
            return o == null ? null : (int) Double.parseDouble(o.toString());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Double doubleOf(Object o) {
        if (o instanceof Number n) return n.doubleValue();
        try {
            return o == null ? null : Double.valueOf(o.toString());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
