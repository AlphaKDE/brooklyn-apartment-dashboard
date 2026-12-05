package dev.alphakde.aptdash.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import dev.alphakde.aptdash.domain.ListingRepository;
import dev.alphakde.aptdash.service.ListingEmailParser.ParsedListing;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest
class IngestServiceTest {
    @Autowired IngestService ingest;
    @Autowired ListingRepository listings;
    @Autowired StabilizedService stabilized;
    @MockitoBean GeocodeService geocoder;

    static final GeocodeService.Place CROWN_HEIGHTS = new GeocodeService.Place(40.6745, -73.9560, "Brooklyn", "Crown Heights");

    @BeforeEach
    void reset() {
        listings.deleteAll();
        stabilized.replace("Brooklyn", Set.of("1000 BERGEN ST"));
    }

    private static ParsedListing item(String address, int price, double beds) {
        return new ParsedListing(address, price, beds, null, null, "streeteasy", Map.of("washerDryer", true), null);
    }

    @Test
    void enrichesAndDedupes() {
        when(geocoder.geocode(anyString())).thenReturn(CROWN_HEIGHTS);
        assertThat(ingest.ingest(List.of(item("1000 Bergen Street #4B", 5200, 2)))).isEqualTo(new IngestService.Counts(1, 0));
        assertThat(ingest.ingest(List.of(item("1000 Bergen Street #4B", 5100, 2)))).isEqualTo(new IngestService.Counts(0, 1));
        var all = listings.findAll();
        assertThat(all).hasSize(1);
        var l = all.getFirst();
        assertThat(l.price).isEqualTo(5100);
        assertThat(l.stabilized).isTrue();
        assertThat(l.borough).isEqualTo("Brooklyn");
        assertThat(l.washerDryer).isTrue();
        assertThat(l.commuteMin).isNotNull().isLessThan(40.0);
    }

    @Test
    void userEditsSurviveReingest() {
        when(geocoder.geocode(anyString())).thenReturn(null);
        ingest.ingest(List.of(item("9 Clark St", 3000, 0)));
        var l = listings.findAll().getFirst();
        l.status = "touring";
        l.notes = "great light";
        l.washerDryer = false;
        l.wdConfirmed = true;
        listings.save(l);
        ingest.ingest(List.of(item("9 Clark St", 3000, 0)));
        var after = listings.findAll().getFirst();
        assertThat(after.status).isEqualTo("touring");
        assertThat(after.notes).isEqualTo("great light");
        assertThat(after.washerDryer).isFalse();
    }

    @Test
    void geocodeFailureKeepsListing() {
        when(geocoder.geocode(anyString())).thenThrow(new IllegalStateException("offline"));
        assertThat(ingest.ingest(List.of(item("1 Main St", 4000, 2)))).isEqualTo(new IngestService.Counts(1, 0));
        assertThat(listings.findAll().getFirst().commuteMin).isNull();
    }
}
