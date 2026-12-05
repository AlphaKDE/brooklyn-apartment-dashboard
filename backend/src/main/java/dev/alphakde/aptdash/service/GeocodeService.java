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

    public record Place(double lat, double lon, String borough, String neighborhood) {}

    private final RestClient http;
    private final GeoCacheRepository cache;

    public GeocodeService(RestClient.Builder builder, GeoCacheRepository cache) {
        this.http = builder.build();
        this.cache = cache;
    }

    public Place geocode(String query) {
        var hit = cache.findById(query);
        if (hit.isPresent()) {
            var e = hit.get();
            return e.found ? new Place(e.lat, e.lon, e.borough, e.neighborhood) : null;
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
        return new Place(coords.get(1).doubleValue(), coords.get(0).doubleValue(),
                (String) props.get("borough"), hood == null ? null : hood.toString());
    }
}
