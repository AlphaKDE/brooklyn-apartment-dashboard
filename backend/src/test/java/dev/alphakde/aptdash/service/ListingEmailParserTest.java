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
        assertThat(ListingEmailParser.parseCard("Condo in Dumbo 1 Main St $1,250,000 2 bd").price()).isNull();
    }

    @Test
    void readsTheNeighborhoodBeforeTheAddress() {
        assertThat(ListingEmailParser.parseCard(
                "Rental unit in Bedford-Stuyvesant 1134 Fulton Street #4S $4,011 base rent 2 bd").neighborhood())
                .isEqualTo("Bedford-Stuyvesant");
        assertThat(ListingEmailParser.parseCard(
                "RENTAL IN CLINTON HILL 97 Grand Avenue #6DD $4,800 base rent 2 Beds 1 Bath").neighborhood())
                .isEqualTo("Clinton Hill");
        var update = ListingEmailParser.parseCard(
                "Updated listing in 55 Jordan Avenue RENTAL IN MCGINLEY SQUARE 55 Jordan Avenue #320 $2,275 1 Bed");
        assertThat(update.neighborhood()).isEqualTo("Mcginley Square");
        assertThat(ListingEmailParser.parseCard("$4500 2 bd 1 ba 12 Main St").neighborhood()).isNull();
    }

    @Test
    void detectsRentedAndDelistedUpdates() {
        assertThat(ListingEmailParser.parseCard(
                "Rented Rental unit in Greenpoint 183 Guernsey Street #3FF $4,745 base rent 2 bd|2 Baths").offMarket()).isTrue();
        assertThat(ListingEmailParser.parseCard(
                "De-listed Rental unit in Bedford-Stuyvesant 126 Sandford Street #9062 $5,600 base rent 2 bd").offMarket()).isTrue();
        assertThat(ListingEmailParser.parseCard(
                "RENTAL IN MCGINLEY SQUARE 55 Jordan Avenue #320 $2,275 OFF-MARKET 1 Bed 1 Bath").offMarket()).isTrue();
        assertThat(ListingEmailParser.parseCard(
                "Rental unit in Bedford-Stuyvesant 1134 Fulton Street #4S $4,011 base rent 2 bd").offMarket()).isFalse();
    }

    @Test
    void stampsListingsWithTheEmailDate() throws Exception {
        String raw = "Date: Fri, 04 Dec 2026 12:00:00 -0500\r\n"
                + new String(fixture().readAllBytes(), StandardCharsets.UTF_8);
        var all = parser.parseEml(new ByteArrayInputStream(raw.getBytes(StandardCharsets.UTF_8)));
        assertThat(all).isNotEmpty()
                .allSatisfy(p -> assertThat(p.seenAt()).isEqualTo(java.time.Instant.parse("2026-12-04T17:00:00Z")));
    }

    @Test
    void skipsZillowMailThatIsNotAListingAlert() throws Exception {
        String raw = new String(fixture().readAllBytes(), StandardCharsets.UTF_8)
                .replaceAll("(?m)^From: .*$", "From: Zillow <my-home@mail.zillow.com>")
                .replace("Subject: 3 new rentals", "Subject: Your Home Report for 1 Example Street - Zestimate");
        assertThat(parser.parseEml(new ByteArrayInputStream(raw.getBytes(StandardCharsets.UTF_8)))).isEmpty();
    }
}
