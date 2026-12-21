package dev.alphakde.aptdash.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.alphakde.aptdash.domain.SearchSettings;
import dev.alphakde.aptdash.domain.SearchSettingsRepository;
import dev.alphakde.aptdash.service.ListingEmailParser.ParsedListing;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.web.client.RestClient;

class ZillowSearchServiceTest {
    private final IngestService ingest = mock(IngestService.class);
    private final BuildingCheckService checks = mock(BuildingCheckService.class);
    private final SearchSettingsRepository settingsRepo = mock(SearchSettingsRepository.class);
    @TempDir Path dir;

    private static Map<String, Object> row(Object zpid, Object price, Object beds, Object baths, String address) {
        Map<String, Object> r = new HashMap<>();
        r.put("zpid", zpid);
        r.put("price", price);
        r.put("beds", beds);
        r.put("baths", baths);
        r.put("address", address);
        r.put("detail_url", "https://www.zillow.com/homedetails/x/" + zpid + "_zpid/");
        r.put("status_text", "Apartment for rent");
        return r;
    }

    // Shapes as the API returns them: units, whole buildings (no beds), hidden addresses, other boroughs.
    private static final List<Map<String, Object>> PAGE = List.of(
            row(2096954967L, 4300, 2, 1.0, "53 S 11th St #6D, Brooklyn, NY 11249"),
            row(2097365013L, 5500, 2, 2.0, "7 Dekalb, 7 Dekalb Ave APT 12S, Brooklyn, NY 11201"),
            row("40.69127--73.927734", null, null, null, "1223 Putnam Ave, Brooklyn, NY"),
            row(466954636L, 2000, 2, 1.0, "(undisclosed Address), Ridgewood, NY 11385"),
            row(2109360229L, 2530, 1, 1.0, "270 Marin Blvd, Jersey City, NJ 07302"),
            row(2121593758L, 5422, 2, 1.0, "649 E 14th St APT 2D, New York, NY 10009"),
            row(2063147721L, 7150, 2, 1.0, "81 Perry St APT 5C, Brooklyn, NY 11201"),
            row(2061732367L, 3200, 2, 1.0, "1948 Bay Ridge Ave Floor 2, Brooklyn, NY 11204"));

    @Test
    void keepsPricedUnitsInTheChosenBoroughsUnderTheCap() {
        var out = ZillowSearchService.toListings(PAGE, List.of("Brooklyn"), 3400, 5600);
        assertThat(out).extracting(ParsedListing::address)
                .containsExactly("53 S 11th St #6D", "7 Dekalb Ave #12S", "1948 Bay Ridge Ave #FL2");
        var first = out.getFirst();
        assertThat(first.price()).isEqualTo(4300);
        assertThat(first.beds()).isEqualTo(2.0);
        assertThat(first.baths()).isEqualTo(1.0);
        assertThat(first.source()).isEqualTo("zillow");
        assertThat(first.url()).contains("2096954967_zpid");
        assertThat(first.seenAt()).isNotNull();
    }

    @Test
    void boroughComesFromTheZip() {
        assertThat(ZillowSearchService.boroughOfZip("1 Main St, Brooklyn, NY 11201")).isEqualTo("Brooklyn");
        assertThat(ZillowSearchService.boroughOfZip("1 Main St, New York, NY 10009")).isEqualTo("Manhattan");
        assertThat(ZillowSearchService.boroughOfZip("61-25 Gates Ave #2, Ridgewood, NY 11385")).isEqualTo("Queens");
        assertThat(ZillowSearchService.boroughOfZip("1 Main St, Bronx, NY 10451")).isEqualTo("Bronx");
        assertThat(ZillowSearchService.boroughOfZip("270 Marin Blvd, Jersey City, NJ 07302")).isNull();
        assertThat(ZillowSearchService.boroughOfZip("1223 Putnam Ave, Brooklyn, NY")).isNull();
    }

    @Test
    void holdsEachSizeToItsOwnBudget() {
        var solo = List.of(row(1L, 3500, 1, 1.0, "1 Main St #1, Brooklyn, NY 11201"),
                row(2L, 3300, 0, 1.0, "2 Main St #2, Brooklyn, NY 11201"),
                row(3L, 5500, 2, 2.0, "3 Main St #3, Brooklyn, NY 11201"));
        assertThat(ZillowSearchService.toListings(solo, List.of("Brooklyn"), 3400, 5600))
                .extracting(ParsedListing::address).containsExactly("2 Main St #2", "3 Main St #3");
        assertThat(ZillowSearchService.toListings(solo, List.of("Brooklyn", "Manhattan"), 3400, 5600)).hasSize(2);
        assertThat(ZillowSearchService.toListings(PAGE, List.of("Manhattan"), 3400, 5600))
                .extracting(ParsedListing::address).containsExactly("649 E 14th St #2D");

        var s = new SearchSettings();
        s.maxSoloRent = 3400;
        s.maxShare = 2800;
        assertThat(ZillowSearchService.searchFor(s)).isEqualTo(new ZillowSearchService.Search(0, 2, 5600));
        var p = ZillowSearchService.params(Map.of("location", "Brooklyn, NY"), new ZillowSearchService.Search(2, 2, 5600), 3);
        assertThat(p).containsEntry("location", "Brooklyn, NY").containsEntry("status", "for_rent")
                .containsEntry("beds_min", "2").containsEntry("price_max", "5600")
                .containsEntry("days_on_zillow_max", "3").containsEntry("sort", "newest");
    }

    /** Serves canned pages instead of calling RapidAPI. */
    private class Fake extends ZillowSearchService {
        final List<Map<String, String>> calls = new ArrayList<>();
        final Integer left;

        Fake(String key, Integer left) {
            this(key, left, "");
        }

        Fake(String key, Integer left, String box) {
            super(ingest, checks, settingsRepo, RestClient.builder(), key, "zillow192.p.rapidapi.com", 3, 10,
                    Duration.ofHours(24), dir.resolve("zillow-search.properties").toString(),
                    List.of("Brooklyn", "Manhattan"), box);
            this.left = left;
        }

        @Override
        Page fetch(Map<String, String> params) {
            calls.add(params);
            return new Page(PAGE, left == null ? null : left - calls.size(), Instant.now().plus(Duration.ofDays(20)));
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void runSearchesIngestsAndRemembersTheRunAcrossRestarts() {
        var s = new SearchSettings();
        s.boroughs = ""; // any borough: search the configured list
        when(settingsRepo.findById(1L)).thenReturn(Optional.of(s));
        when(ingest.ingest(any())).thenReturn(new IngestService.Counts(2, 1));
        var zillow = new Fake("k", 95);
        assertThat(zillow.due(Instant.now())).isTrue();

        var r = zillow.run();
        assertThat(zillow.calls).hasSize(2); // one per borough
        assertThat(zillow.calls).extracting(c -> c.get("location")).containsExactly("Brooklyn, NY", "Manhattan, NY");
        assertThat(zillow.calls.getFirst()).containsEntry("days_on_zillow_max", "14");
        assertThat(r.requestsLeft()).isEqualTo(93);
        ArgumentCaptor<Collection<ParsedListing>> sent = ArgumentCaptor.forClass(Collection.class);
        verify(ingest).ingest(sent.capture());
        assertThat(sent.getValue()).extracting(ParsedListing::address).doesNotHaveDuplicates();
        verify(checks).checkSoon();

        var restarted = new Fake("k", 93);
        assertThat(restarted.due(Instant.now())).isFalse();
        assertThat(restarted.due(Instant.now().plus(Duration.ofHours(25)))).isTrue();
        assertThat(restarted.status().requestsLeft()).isEqualTo(93);
        assertThat(restarted.status().lastOk()).isTrue();
        restarted.run();
        assertThat(restarted.calls.getFirst()).containsEntry("days_on_zillow_max", "3");
    }

    @Test
    void stopsEarlyToKeepPartOfTheMonthlyPlan() {
        var s = new SearchSettings();
        s.boroughs = "Brooklyn,Manhattan";
        when(settingsRepo.findById(1L)).thenReturn(Optional.of(s));
        when(ingest.ingest(any())).thenReturn(new IngestService.Counts(0, 0));
        var zillow = new Fake("k", 11);
        zillow.run();
        assertThat(zillow.calls).hasSize(1); // 10 left after the first: keep them
        assertThat(zillow.status().lastMessage()).contains("stopped early");
    }

    @Test
    void offWithoutAKey() {
        var zillow = new Fake("", 95);
        assertThat(zillow.configured()).isFalse();
        zillow.scheduled();
        assertThat(zillow.calls).isEmpty();
        assertThatThrownBy(zillow::run).hasMessageContaining("rapidapi-key");
    }

    @Test
    void searchesTheSidebarBoroughsWhenSomeArePicked() {
        var s = new SearchSettings();
        s.boroughs = "Queens";
        assertThat(ZillowSearchService.boroughs(s, List.of("Brooklyn", "Manhattan"))).containsExactly("Queens");
        s.boroughs = "";
        assertThat(ZillowSearchService.boroughs(s, List.of("Brooklyn", "Manhattan"))).containsExactly("Brooklyn", "Manhattan");
    }

    @Test
    void oneRequestCoversTheCommuteBox() {
        when(settingsRepo.findById(1L)).thenReturn(Optional.of(new SearchSettings()));
        when(ingest.ingest(any())).thenReturn(new IngestService.Counts(0, 0));
        var zillow = new Fake("k", 90, "40.64,-74.03,40.80,-73.90");
        zillow.run();
        assertThat(zillow.calls).hasSize(1);
        assertThat(zillow.calls.getFirst()).containsEntry("swlat", "40.64").containsEntry("nelon", "-73.90")
                .doesNotContainKey("location").containsEntry("status", "for_rent");
    }

    @Test
    void looksBackFarEnoughToCoverTimeTheAppWasOff() {
        var now = Instant.parse("2026-12-21T01:00:00Z");
        assertThat(ZillowSearchService.lookbackDays(null, now)).isEqualTo(14);
        assertThat(ZillowSearchService.lookbackDays(now.minus(Duration.ofHours(12)), now)).isEqualTo(3);
        assertThat(ZillowSearchService.lookbackDays(now.minus(Duration.ofDays(8)), now)).isEqualTo(9);
        assertThat(ZillowSearchService.lookbackDays(now.minus(Duration.ofDays(40)), now)).isEqualTo(14);
    }
}
