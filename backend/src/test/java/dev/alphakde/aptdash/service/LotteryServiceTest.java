package dev.alphakde.aptdash.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class LotteryServiceTest {
    static final List<Map<String, Object>> ROWS = List.of(
            Map.of("lottery_id", "1", "lottery_name", "Bergen Tower ", "borough", "Brooklyn",
                    "lottery_end_date", "2027-01-10T00:00:00.000", "unit_count", "40", "unit_distribution_studio", "10",
                    "applied_income_ami_moderate", "12", "applied_income_ami_low", "20"),
            Map.of("lottery_id", "2", "lottery_name", "Low Only", "borough", "Brooklyn",
                    "lottery_end_date", "2026-12-20T00:00:00.000", "unit_count", "30", "applied_income_ami_low", "30"),
            Map.of("lottery_id", "3", "lottery_name", "Midtown", "borough", "Manhattan",
                    "lottery_end_date", "2027-02-01T00:00:00.000", "unit_count", "5", "applied_income_ami_middle", "5"));

    @Test
    void amiBands2026() {
        assertThat(LotteryService.amiCategory(95_000, 1)).isEqualTo("low");
        assertThat(LotteryService.amiCategory(121_800, 1)).isEqualTo("moderate");
        assertThat(LotteryService.amiCategory(135_000, 1)).isEqualTo("moderate");
        assertThat(LotteryService.amiCategory(150_000, 1)).isEqualTo("middle");
        assertThat(Math.round(LotteryService.amiPercent(118_800, 1))).isEqualTo(100);
    }

    @Test
    void annotateMarksEligibilityAndFiltersBorough() {
        var out = LotteryService.annotate(ROWS, 135_000, 1, List.of("Brooklyn"));
        assertThat(out).extracting(LotteryService.Lottery::lotteryId).containsExactly("1", "2");
        assertThat(out.get(0).eligible()).isTrue();
        assertThat(out.get(0).unitsInYourBand()).isEqualTo(12);
        assertThat(out.get(0).name()).isEqualTo("Bergen Tower");
        assertThat(out.get(0).deadline()).isEqualTo("2027-01-10");
        assertThat(out.get(0).url()).endsWith("/1");
        assertThat(out.get(1).eligible()).isFalse();
    }

    @Test
    void annotateWithoutIncome() {
        var out = LotteryService.annotate(ROWS, null, 1, List.of());
        assertThat(out).hasSize(3).allMatch(l -> l.eligible() == null);
    }

    @Test
    void fetchOpenQueriesByDeadline() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(Matchers.startsWith(LotteryService.DATASET_URL)))
                .andExpect(queryParam("$where", Matchers.containsString("2026-12-05")))
                .andRespond(withSuccess("[{\"lottery_id\":\"1\",\"borough\":\"Brooklyn\"}]", MediaType.APPLICATION_JSON));
        var rows = new LotteryService(builder).fetchOpen(LocalDate.of(2026, 12, 5));
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst()).containsEntry("lottery_id", "1");
        server.verify();
    }
}
