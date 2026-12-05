package dev.alphakde.aptdash.service;

import static org.assertj.core.api.Assertions.assertThat;

import dev.alphakde.aptdash.service.ListingEmailParser.ParsedListing;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class ListingEmailParserTest {
    private final ListingEmailParser parser = new ListingEmailParser();

    private InputStream fixture() {
        return getClass().getResourceAsStream("/fixtures/streeteasy_alert.eml");
    }

    @Test
    void parsesStreetEasyAlert() throws Exception {
        Map<String, ParsedListing> byAddr = parser.parseEml(fixture()).stream()
                .collect(Collectors.toMap(ParsedListing::address, Function.identity()));
        assertThat(byAddr).containsOnlyKeys("1000 Bergen Street #4B", "55 Hanson Place #2C", "50 Bridge Park Drive #12A");

        var bergen = byAddr.get("1000 Bergen Street #4B");
        assertThat(bergen.price()).isEqualTo(5200);
        assertThat(bergen.beds()).isEqualTo(2.0);
        assertThat(bergen.features()).containsEntry("washerDryer", true).containsEntry("gym", true).containsEntry("noFee", true);
        assertThat(bergen.source()).isEqualTo("streeteasy");

        var hanson = byAddr.get("55 Hanson Place #2C");
        assertThat(hanson.beds()).isEqualTo(0.0);
        assertThat(hanson.features()).containsEntry("concession", true).containsEntry("doorman", true);
    }

    @Test
    void ignoresUnrelatedSenders() throws Exception {
        String raw = new String(fixture().readAllBytes(), StandardCharsets.UTF_8)
                .replace("streeteasy.com>", "example.org>")
                .replace("StreetEasy", "Someone")
                .replace("Subject: 3 new rentals", "Subject: hi");
        assertThat(parser.parseEml(new ByteArrayInputStream(raw.getBytes(StandardCharsets.UTF_8)))).isEmpty();
    }

    @Test
    void parsesPriceFormats() {
        assertThat(ListingEmailParser.parseCard("$4500 2 bd 1 ba 12 Main St").price()).isEqualTo(4500);
        assertThat(ListingEmailParser.parseCard("Studio $2,950 9 Clark St").beds()).isEqualTo(0.0);
    }
}
