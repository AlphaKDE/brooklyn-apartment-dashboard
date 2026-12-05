package dev.alphakde.aptdash.service;

import static org.assertj.core.api.Assertions.assertThat;

import dev.alphakde.aptdash.domain.Listing;
import dev.alphakde.aptdash.domain.SearchSettings;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

class ScoringServiceTest {
    private final ScoringService scoring = new ScoringService();
    private final SearchSettings s = new SearchSettings();

    private Listing base(Consumer<Listing> tweak) {
        Listing l = new Listing();
        l.price = 5000;
        l.beds = 2.0;
        l.commuteMin = 20.0;
        l.borough = "Brooklyn";
        l.washerDryer = true;
        l.wdConfirmed = true;
        tweak.accept(l);
        return l;
    }

    @Test
    void shareSplitsByBedrooms() {
        assertThat(ScoringService.yourShare(5400, 2.0)).isEqualTo(2700.0);
        assertThat(ScoringService.yourShare(3000, 0.0)).isEqualTo(3000.0);
        assertThat(ScoringService.yourShare(null, 2.0)).isNull();
    }

    @Test
    void perfectListingScores100() {
        var r = scoring.score(base(l -> {
            l.gym = true; l.doorman = true; l.newDev = true; l.stabilized = true; l.noFee = true;
        }), s);
        assertThat(r.passes()).isTrue();
        assertThat(r.score()).isEqualTo(100.0);
    }

    @Test
    void pricePointsScaleBetweenIdealAndMax() {
        double cheap = scoring.score(base(l -> l.price = 5000), s).score();
        double mid = scoring.score(base(l -> l.price = 5300), s).score();
        double top = scoring.score(base(l -> l.price = 5600), s).score();
        assertThat(cheap).isGreaterThan(mid);
        assertThat(mid).isGreaterThan(top);
        assertThat(scoring.score(base(l -> l.price = 5800), s).passes()).isFalse();
    }

    @Test
    void commuteFilterUsesTierBCutoff() {
        assertThat(scoring.score(base(l -> l.commuteMin = 39.0), s).passes()).isTrue();
        var r = scoring.score(base(l -> l.commuteMin = 44.0), s);
        assertThat(r.passes()).isFalse();
        assertThat(r.reasons().getFirst()).contains("commute");
    }

    @Test
    void unknownWasherDryerIsAFlagNotAFail() {
        var r = scoring.score(base(l -> { l.washerDryer = null; l.wdConfirmed = false; }), s);
        assertThat(r.passes()).isTrue();
        assertThat(r.flags()).contains("confirm washer/dryer");
        assertThat(scoring.score(base(l -> l.washerDryer = false), s).passes()).isFalse();
    }

    @Test
    void boroughFilter() {
        assertThat(scoring.score(base(l -> l.borough = "Manhattan"), s).passes()).isFalse();
        s.boroughs = "Brooklyn, Manhattan";
        assertThat(scoring.score(base(l -> l.borough = "Manhattan"), s).passes()).isTrue();
    }

    @Test
    void studioUsesSoloCap() {
        assertThat(scoring.score(base(l -> { l.price = 3300; l.beds = 0.0; }), s).passes()).isTrue();
        assertThat(scoring.score(base(l -> { l.price = 3600; l.beds = 0.0; }), s).passes()).isFalse();
    }
}
