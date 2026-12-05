package dev.alphakde.aptdash.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class CommuteServiceTest {
    private final CommuteService commute = new CommuteService();

    @Test
    void stationTableIsSane() {
        Map<String, Double> byName = commute.stations().stream()
                .collect(Collectors.toMap(s -> s.name() + " " + s.routes(), CommuteService.Station::minutes, (a, b) -> a));
        assertThat(byName.get("Chambers St 1 2 3")).isLessThan(10);
        assertThat(byName.get("Jay St-MetroTech A C F FX")).isBetween(15.0, 25.0);
        assertThat(commute.stations()).hasSizeGreaterThan(400);
    }

    @Test
    void tiersByNeighborhood() {
        assertTier(40.6960, -73.9937, Set.of("A"));          // Brooklyn Heights
        assertTier(40.6745, -73.9560, Set.of("A", "B"));     // Crown Heights, Franklin Av
        assertTier(40.6995, -73.9116, Set.of("B", "C"));     // Bushwick, Myrtle-Wyckoff
        assertTier(40.5755, -73.9810, Set.of("out"));        // Coney Island
    }

    private void assertTier(double lat, double lon, Set<String> want) {
        var c = commute.estimate(lat, lon);
        assertThat(c).isNotNull();
        assertThat(want).contains(CommuteService.tier(c.minutes()));
    }

    @Test
    void nextDoorIsAWalk() {
        assertThat(commute.estimate(40.7140, -74.0130).minutes()).isLessThan(6);
    }
}
