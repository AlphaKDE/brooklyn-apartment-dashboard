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
    @MockitoBean BuildingRecordService buildings; // never call the city's API from tests

    static final GeocodeService.Place CROWN_HEIGHTS = new GeocodeService.Place(40.6745, -73.9560, "Brooklyn", "Crown Heights", null);

    @BeforeEach
    void reset() {
        listings.deleteAll();
        stabilized.replace("Brooklyn", Set.of("1000 BERGEN ST"));
    }

    private static ParsedListing item(String address, int price, double beds) {
        return new ParsedListing(address, price, beds, null, null, "streeteasy", Map.of("washerDryer", true), null, null);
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

    private static ParsedListing inHood(String address, String neighborhood) {
        return new ParsedListing(address, 4800, 2.0, null, null, "streeteasy", Map.of(), null, neighborhood);
    }

    private static GeocodeService.Place place(String borough, String hood, String label) {
        return new GeocodeService.Place(40.68, -73.96, borough, hood, label);
    }

    @Test
    void picksTheBoroughWhoseNeighborhoodTheEmailNames() {
        // 10 Lexington Ave exists in Manhattan (Flatiron) and Brooklyn (Clinton Hill).
        when(geocoder.geocode("10 Lexington Avenue #4D, Brooklyn, NY"))
                .thenReturn(place("Brooklyn", "Clinton Hill", "10 LEXINGTON AVENUE, Brooklyn, NY, USA"));
        when(geocoder.geocode("10 Lexington Avenue #4D, Manhattan, NY"))
                .thenReturn(place("Manhattan", "Flatiron District", "10 LEXINGTON AVENUE, Manhattan, NY, USA"));
        ingest.ingest(List.of(inHood("10 Lexington Avenue #4D", "Clinton Hill")));
        var l = listings.findAll().getFirst();
        assertThat(l.borough).isEqualTo("Brooklyn");
        assertThat(l.neighborhood).isEqualTo("Clinton Hill");
    }

    @Test
    void wrongHouseNumberMeansNotInNyc() {
        // 55 Jordan Ave is in Jersey City; GeoSearch falls back to 18520 Jordan Ave, Queens.
        when(geocoder.geocode(anyString())).thenReturn(place("Queens", "St. Albans", "18520 JORDAN AVENUE, Queens, NY, USA"));
        ingest.ingest(List.of(inHood("55 Jordan Avenue #320", "Mcginley Square")));
        var l = listings.findAll().getFirst();
        assertThat(l.borough).isEqualTo(IngestService.NOT_IN_NYC);
        assertThat(l.lat).isNull();
    }

    @Test
    void reingestRelocatesWhenTheNeighborhoodDisagrees() {
        when(geocoder.geocode(anyString())).thenReturn(place("Staten Island", "Grymes Hill", null));
        ingest.ingest(List.of(item("97 Grand Avenue #6DD", 4800, 2)));
        assertThat(listings.findAll().getFirst().borough).isEqualTo("Staten Island");

        when(geocoder.geocode("97 Grand Avenue #6DD, Brooklyn, NY"))
                .thenReturn(place("Brooklyn", "Clinton Hill", "97 GRAND AVENUE, Brooklyn, NY, USA"));
        ingest.ingest(List.of(inHood("97 Grand Avenue #6DD", "Clinton Hill")));
        var l = listings.findAll().getFirst();
        assertThat(l.borough).isEqualTo("Brooklyn");
        assertThat(l.commuteMin).isNotNull();
    }

    @Test
    void neighborhoodNamesMatchDespiteSpelling() {
        assertThat(IngestService.sameName("Cypress Hills", "Cypres Hills")).isTrue();
        assertThat(IngestService.sameName("Prospect-Lefferts Gardens", "Prospect Lefferts Gardens")).isTrue();
        assertThat(IngestService.sameName("Clinton Hill", "Clinton")).isFalse();
    }

    @Test
    void checksTheBuildingRecordWhenTheAddressHasBuildingIds() {
        when(geocoder.geocode(anyString())).thenReturn(new GeocodeService.Place(40.68, -73.96, "Brooklyn",
                "Bedford-Stuyvesant", "1044 BEDFORD AVENUE, Brooklyn, NY, USA", "3019500033", "3426102"));
        when(buildings.fetch(org.mockito.ArgumentMatchers.eq("3426102"), org.mockito.ArgumentMatchers.eq("3019500033"),
                org.mockito.ArgumentMatchers.any()))
                .thenReturn(new BuildingRecordService.Record("996161", 24, 28, 7, 31, 0, 2));
        org.mockito.Mockito.doCallRealMethod().when(buildings).apply(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
        ingest.ingest(List.of(item("1044 Bedford Avenue #6D", 4350, 2)));
        var saved = listings.findAll().getFirst();
        assertThat(saved.bbl).isEqualTo("3019500033");
        assertThat(saved.buildingCheckedAt).isNull(); // the import itself never waits on the city's API
        org.mockito.Mockito.verify(buildings, org.mockito.Mockito.never()).fetch(anyString(), anyString(),
                org.mockito.ArgumentMatchers.any());

        assertThat(ingest.needingBuildingCheck()).containsExactly(saved.id);
        assertThat(ingest.checkBuilding(saved.id)).isTrue();
        var l = listings.findAll().getFirst();
        assertThat(ingest.needingBuildingCheck()).isEmpty();
        assertThat(l.price).isEqualTo(4350);
        assertThat(l.hpdBuildingId).isEqualTo("996161");
        assertThat(l.openClassC).isEqualTo(7);
        assertThat(l.buildingCheckedAt).isNotNull();
    }

    @Test
    void cityApiFailureLeavesTheBuildingUnchecked() {
        when(geocoder.geocode(anyString())).thenReturn(new GeocodeService.Place(40.68, -73.96, "Brooklyn",
                "Bedford-Stuyvesant", null, "3019500033", "3426102"));
        when(buildings.fetch(anyString(), anyString(), org.mockito.ArgumentMatchers.any()))
                .thenThrow(new IllegalStateException("service unavailable"));
        assertThat(ingest.ingest(List.of(item("1044 Bedford Avenue #6D", 4350, 2)))).isEqualTo(new IngestService.Counts(1, 0));
        Long id = listings.findAll().getFirst().id;
        assertThat(ingest.checkBuilding(id)).isFalse();
        assertThat(listings.findAll().getFirst().buildingCheckedAt).isNull();
        assertThat(ingest.needingBuildingCheck()).containsExactly(id); // retried after the next pull
    }

    private static ParsedListing seen(boolean offMarket, String when) {
        return new ParsedListing("950 Bedford Avenue #7C", 4299, 2.0, null, null, "streeteasy", Map.of(), null, null,
                offMarket, java.time.Instant.parse(when));
    }

    @Test
    void offMarketStaysOffUntilANewerEmailShowsItActive() {
        when(geocoder.geocode(anyString())).thenReturn(null);
        ingest.ingest(List.of(seen(false, "2026-12-01T12:00:00Z"), seen(true, "2026-12-04T12:00:00Z")));
        assertThat(listings.findAll().getFirst().offMarket).isTrue();

        // A re-pull replays the older active alert: still off the market.
        ingest.ingest(List.of(seen(false, "2026-12-01T12:00:00Z")));
        assertThat(listings.findAll().getFirst().offMarket).isTrue();

        // Relisted later.
        ingest.ingest(List.of(seen(false, "2026-12-10T12:00:00Z")));
        var l = listings.findAll().getFirst();
        assertThat(l.offMarket).isFalse();
        assertThat(l.lastSeenAt).isEqualTo(java.time.Instant.parse("2026-12-10T12:00:00Z"));
    }

    @Test
    void geocodeFailureKeepsListing() {
        when(geocoder.geocode(anyString())).thenThrow(new IllegalStateException("offline"));
        assertThat(ingest.ingest(List.of(item("1 Main St", 4000, 2)))).isEqualTo(new IngestService.Counts(1, 0));
        assertThat(listings.findAll().getFirst().commuteMin).isNull();
    }

    @Test
    void sameUnitFromAnotherSiteIsOneListing() {
        when(geocoder.geocode(anyString())).thenReturn(null);
        ingest.ingest(List.of(new ParsedListing("53 South 11th Street #6D", 4400, 2.0, 1.0, "https://streeteasy.com/x",
                "streeteasy", Map.of(), null, null)));
        var c = ingest.ingest(List.of(new ParsedListing("53 S 11th St #6D", 4300, 2.0, 1.0, "https://www.zillow.com/x",
                "zillow", Map.of(), null, null)));
        assertThat(c).isEqualTo(new IngestService.Counts(0, 1));
        var l = listings.findAll().getFirst();
        assertThat(listings.count()).isEqualTo(1);
        assertThat(l.price).isEqualTo(4300);
        assertThat(l.source).isEqualTo("streeteasy"); // keeps the site it was found on first
        assertThat(l.url).isEqualTo("https://streeteasy.com/x");
    }

    @Test
    void matchKeyIgnoresSpelling() {
        assertThat(IngestService.matchKey("53 South 11th Street #6D")).isEqualTo(IngestService.matchKey("53 S 11th St APT 6D"));
        assertThat(IngestService.matchKey("1948 Bay Ridge Avenue Floor 2")).isEqualTo(IngestService.matchKey("1948 Bay Ridge Ave #FL2"));
        assertThat(IngestService.matchKey("53 S 11th St #6D")).isNotEqualTo(IngestService.matchKey("53 S 11th St #6E"));
    }
}
