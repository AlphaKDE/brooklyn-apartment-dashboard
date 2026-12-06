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

    private static Listing record(Listing l, int units, int classC, int complaints, int heat) {
        l.buildingCheckedAt = java.time.Instant.now();
        l.hpdBuildingId = "996161";
        l.buildingUnits = units;
        l.openViolations = classC;
        l.openClassC = classC;
        l.complaints12m = complaints;
        l.heatComplaints12m = heat;
        return l;
    }

    @Test
    void uncheckedBuildingCostsNothing() {
        var b = ScoringService.building(base(l -> {}));
        assertThat(b.level()).isEqualTo("unknown");
        assertThat(b.penalty()).isZero();
    }

    @Test
    void buildingPenaltyScalesWithSize() {
        // 1044 Bedford Ave on 2026-12-05: 24 apartments, 7 open Class C, 31 complaints, 0 heat.
        var bad = ScoringService.building(record(base(l -> {}), 24, 7, 31, 0));
        assertThat(bad.penalty()).isEqualTo(8); // hazards 5 (capped) + complaints 3
        assertThat(bad.level()).isEqualTo("bad");
        assertThat(bad.hpdUrl()).endsWith("/building/996161");

        // The same counts in a 400-unit tower barely register.
        var tower = ScoringService.building(record(base(l -> {}), 400, 7, 31, 0));
        assertThat(tower.penalty()).isZero();
        assertThat(tower.level()).isEqualTo("ok");

        assertThat(ScoringService.building(record(base(l -> {}), 40, 0, 0, 0)).level()).isEqualTo("ok");
    }

    @Test
    void heatComplaintsCountDouble() {
        assertThat(ScoringService.building(record(base(l -> {}), 10, 0, 8, 0)).penalty()).isEqualTo(2);
        assertThat(ScoringService.building(record(base(l -> {}), 10, 0, 8, 8)).penalty()).isEqualTo(4);
    }

    @Test
    void penaltyComesOffTheScoreButNeverFailsAListing() {
        var clean = scoring.score(base(l -> l.gym = true), s);
        var rough = scoring.score(record(base(l -> l.gym = true), 24, 7, 31, 0), s);
        assertThat(rough.score()).isEqualTo(clean.score() - 8);
        assertThat(rough.passes()).isTrue();
    }

    @Test
    void offMarketListingsFailWithAReason() {
        var r = scoring.score(base(l -> l.offMarket = true), s);
        assertThat(r.passes()).isFalse();
        assertThat(r.reasons()).contains("off the market (rented or de-listed)");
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

    @Test
    void twoBathsBeatOneForASharedApartment() {
        var oneBath = scoring.score(base(l -> l.baths = 1.0), s);
        var bathAndHalf = scoring.score(base(l -> l.baths = 1.5), s);
        var twoBaths = scoring.score(base(l -> l.baths = 2.0), s);
        assertThat(bathAndHalf.score()).isEqualTo(oneBath.score() + 5);
        assertThat(twoBaths.score()).isEqualTo(oneBath.score() + 10);
        assertThat(ScoringService.bathPoints(3.0, 2.0)).isEqualTo(5); // 3 roommates, 2 baths: partial
        assertThat(ScoringService.bathPoints(1.0, 1.0)).isZero(); // living alone: one bath is fine
        assertThat(ScoringService.bathPoints(2.0, null)).isZero();
    }

    @Test
    void scoreStaysWithinOneHundred() {
        var best = scoring.score(base(l -> {
            l.price = 4000;
            l.baths = 2.0;
            l.gym = l.doorman = l.roof = l.noFee = true;
            l.stabilized = true;
        }), s);
        assertThat(best.score()).isEqualTo(100.0);
    }
}
