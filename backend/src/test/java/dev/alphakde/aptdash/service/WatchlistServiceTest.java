package dev.alphakde.aptdash.service;

import static org.assertj.core.api.Assertions.assertThat;

import dev.alphakde.aptdash.domain.Listing;
import dev.alphakde.aptdash.domain.WatchedBuilding;
import org.junit.jupiter.api.Test;

class WatchlistServiceTest {
    static Listing listing(String address, String borough, String bin) {
        var l = new Listing();
        l.address = address;
        l.borough = borough;
        l.bin = bin;
        return l;
    }

    static WatchedBuilding watched(String address, String borough, String bin) {
        var w = new WatchedBuilding();
        w.buildingKey = IngestService.buildingKey(address);
        w.borough = borough;
        w.bin = bin;
        return w;
    }

    @Test
    void buildingAddressDropsTheUnit() {
        assertThat(IngestService.buildingAddress("53 South 11th Street #6D, Brooklyn")).isEqualTo("53 South 11th Street");
        assertThat(IngestService.buildingAddress("1948 Bay Ridge Avenue Floor 2")).isEqualTo("1948 Bay Ridge Avenue");
        assertThat(IngestService.buildingKey("53 S 11th St APT 2A")).isEqualTo(IngestService.buildingKey("53 South 11th Street #6D"));
    }

    @Test
    void otherUnitsInTheSameBuildingMatch() {
        var w = watched("53 South 11th Street #6D", "Brooklyn", null);
        assertThat(WatchlistService.matches(w, listing("53 S 11th St APT 2A", "Brooklyn", null))).isTrue();
        assertThat(WatchlistService.matches(w, listing("55 S 11th St #2A", "Brooklyn", null))).isFalse();
    }

    @Test
    void sameStreetAddressInAnotherBoroughIsADifferentBuilding() {
        var w = watched("100 W 10th St #3", "Manhattan", null);
        assertThat(WatchlistService.matches(w, listing("100 W 10th St #5", "Brooklyn", null))).isFalse();
        assertThat(WatchlistService.matches(w, listing("100 W 10th St #5", null, null))).isTrue();
    }

    @Test
    void buildingIdWinsWhenBothAreKnown() {
        var w = watched("1 Main St #1", "Brooklyn", "3001234");
        assertThat(WatchlistService.matches(w, listing("2 Front St #9", "Brooklyn", "3001234"))).isTrue(); // corner entrance
        assertThat(WatchlistService.matches(w, listing("1 Main St #2", "Brooklyn", "3009999"))).isFalse();
        assertThat(WatchlistService.realBin("3000000")).isNull();
    }
}
