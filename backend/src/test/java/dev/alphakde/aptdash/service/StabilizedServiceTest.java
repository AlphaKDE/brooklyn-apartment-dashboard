package dev.alphakde.aptdash.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class StabilizedServiceTest {
    @Test
    void parsesDhcrRows() throws IOException {
        String text = new String(getClass().getResourceAsStream("/fixtures/dhcr_lines.txt").readAllBytes(),
                StandardCharsets.UTF_8);
        assertThat(StabilizedService.parseLines(text.lines().toList()))
                .containsExactlyInAnyOrder("1000 BERGEN ST", "55 HANSON PL", "123 E 18 ST", "2101 CLARENDON RD");
    }
}
