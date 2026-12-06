package dev.alphakde.aptdash.service;

import dev.alphakde.aptdash.domain.GeoCacheEntry;
import dev.alphakde.aptdash.domain.GeoCacheRepository;
import java.util.List;
import java.util.Map;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

/** Geocodes NYC addresses with NYC Planning Labs GeoSearch (free, no API key), cached in the database. */
@Service
public class GeocodeService {
    static final String GEOSEARCH_URL = "https://geosearch.planninglabs.nyc/v2/search";

    /**
     * {@code label} is the address GeoSearch matched, e.g. "180 FRANKLIN AVENUE, Brooklyn, NY, USA".
     * {@code bbl} (tax lot) and {@code bin} (building) key the city's open-data sets.
     */
    public record Place(double lat, double lon, String borough, String neighborhood, String label, String bbl, String bin) {
        public Place(double lat, double lon, String borough, String neighborhood, String label) {
            this(lat, lon, borough, neighborhood, label, null, null);
        }
    }

    private final RestClient http;
    private final GeoCacheRepository cache;

    public GeocodeService(RestClient.Builder builder, GeoCacheRepository cache) {
        var timeouts = new org.springframework.http.client.SimpleClientHttpRequestFactory();
        timeouts.setConnectTimeout(java.time.Duration.ofSeconds(10));
        timeouts.setReadTimeout(java.time.Duration.ofSeconds(20)); // a hung lookup must not stall an email pull
        this.http = builder.requestFactory(timeouts).build();
        this.cache = cache;
    }

    public Place geocode(String query) {
        var hit = cache.findById(query);
        // Entries cached before labels and building ids were stored: look them up again.
        if (hit.isPresent() && !(hit.get().found && (hit.get().label == null || hit.get().bbl == null))) {
            var e = hit.get();
            return e.found ? new Place(e.lat, e.lon, e.borough, e.neighborhood, e.label, e.bbl, e.bin) : null;
        }
        Place place = lookup(query);
        var e = new GeoCacheEntry();
        e.query = query;
        e.found = place != null;
        if (place != null) {
            e.lat = place.lat();
            e.lon = place.lon();
            e.borough = place.borough();
            e.neighborhood = place.neighborhood();
            e.label = place.label();
            e.bbl = place.bbl();
            e.bin = place.bin();
        }
        cache.save(e);
        return place;
    }

    @SuppressWarnings("unchecked")
    Place lookup(String query) {
        Map<String, Object> body = http.get()
                .uri(GEOSEARCH_URL + "?text={q}&size=1", query)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
        if (body == null) return null;
        var features = (List<Map<String, Object>>) body.get("features");
        if (features == null || features.isEmpty()) return null;
        var f = features.getFirst();
        var coords = (List<Number>) ((Map<String, Object>) f.get("geometry")).get("coordinates");
        var props = (Map<String, Object>) f.getOrDefault("properties", Map.of());
        Object hood = props.getOrDefault("neighbourhood", props.get("locality"));
        var addendum = (Map<String, Object>) props.getOrDefault("addendum", Map.of());
        var pad = (Map<String, Object>) addendum.getOrDefault("pad", Map.of());
        return new Place(coords.get(1).doubleValue(), coords.get(0).doubleValue(),
                (String) props.get("borough"), hood == null ? null : hood.toString(), (String) props.get("label"),
                (String) pad.get("bbl"), (String) pad.get("bin"));
    }
}
