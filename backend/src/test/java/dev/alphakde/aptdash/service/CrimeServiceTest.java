package dev.alphakde.aptdash.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CrimeServiceTest {
    private final BuildingRecordService city = mock(BuildingRecordService.class);
    private final CrimeService crime = new CrimeService(city, true);

    private static List<Map<String, Object>> offenses(Object... kv) {
        var rows = new java.util.ArrayList<Map<String, Object>>();
        for (int i = 0; i < kv.length; i += 2) rows.add(Map.of("ofns_desc", kv[i], "n", kv[i + 1]));
        return rows;
    }

    @Test
    void sumsFeloniesFromBothYearsAndCountsShootingsWithinTheRadius() {
        when(city.get(eq(CrimeService.YTD), argThat(p -> p.get("$select").startsWith("ofns_desc"))))
                .thenReturn(offenses("ROBBERY", "4", "FELONY ASSAULT", "6", "GRAND LARCENY", "20"));
        when(city.get(eq(CrimeService.HISTORIC), argThat(p -> p.get("$select").startsWith("ofns_desc"))))
                .thenReturn(offenses("RAPE", "1", "BURGLARY", "3"));
        when(city.get(eq(CrimeService.SHOOTINGS), any())).thenReturn(List.of(
                Map.of("latitude", "40.6890", "longitude", "-73.9500"),   // right there
                Map.of("latitude", "40.6920", "longitude", "-73.9545"))); // in the box corner, ~500 m away

        var c = crime.lookup(40.6890, -73.9500, LocalDate.of(2026, 9, 30));
        assertThat(c).isEqualTo(new CrimeService.Counts(11, 34, 1));
        verify(city).get(eq(CrimeService.YTD), argThat(p -> p.get("$where").contains("cmplnt_fr_dt >= '2025-10-01")
                && p.get("$where").contains("within_circle(lat_lon, 40.689000, -73.950000, 400)")
                && p.get("$where").contains("law_cat_cd = 'FELONY'")));
    }

    @Test
    void aWindowInsideOneYearSkipsTheHistoricSet() {
        when(city.get(any(), any())).thenReturn(List.of());
        crime.lookup(40.69, -73.95, LocalDate.of(2026, 12, 31));
        verify(city, never()).get(eq(CrimeService.HISTORIC), any());
    }

    @Test
    void dataThroughFallsBackToHistoricEarlyInTheYear() {
        when(city.get(eq(CrimeService.YTD), any())).thenReturn(List.of(Map.of()));
        when(city.get(eq(CrimeService.HISTORIC), any())).thenReturn(List.of(Map.of("latest", "2026-12-31T00:00:00.000")));
        assertThat(crime.dataThrough(LocalDate.of(2027, 2, 1))).isEqualTo(LocalDate.of(2026, 12, 31));
    }
}
