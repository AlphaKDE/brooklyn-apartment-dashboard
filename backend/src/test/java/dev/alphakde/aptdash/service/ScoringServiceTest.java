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

    private static Listing crime(Listing l, double lat, int violent) {
        l.lat = lat;
        l.lon = -73.95;
        l.crimeViolent = violent;
        l.crimeFelonies = violent * 3;
        l.crimeShootings = 0;
        l.crimeCheckedAt = java.time.Instant.now();
        return l;
    }

    @Test
    void uncheckedCrimeCostsNothing() {
        var r = scoring.score(base(l -> {}), s, new int[] {1, 2, 3, 4, 5});
        assertThat(r.safety().level()).isEqualTo("unknown");
        assertThat(r.safety().penalty()).isZero();
    }

    @Test
    void crimeIsRankedAgainstYourOtherListingLocations() {
        var listings = new java.util.ArrayList<Listing>();
        for (int i = 0; i <= 10; i++) { final int v = i * 10; final double lat = 40.60 + i * 0.01; listings.add(base(l -> crime(l, lat, v))); }
        // a second unit in the same building counts once
        listings.add(base(l -> crime(l, 40.60, 0)));
        int[] ranks = ScoringService.crimeRanks(listings);
        assertThat(ranks).hasSize(11);

        var quiet = ScoringService.safety(listings.get(0), ranks, 5);
        assertThat(quiet.level()).isEqualTo("low");
        assertThat(quiet.percentile()).isZero();
        assertThat(quiet.penalty()).isZero();

        var middle = ScoringService.safety(listings.get(5), ranks, 5);
        assertThat(middle.level()).isEqualTo("average");
        assertThat(middle.penalty()).isZero(); // nothing off at or below the median

        var worst = ScoringService.safety(listings.get(10), ranks, 5);
        assertThat(worst.level()).isEqualTo("high");
        assertThat(worst.percentile()).isEqualTo(100);
        assertThat(worst.penalty()).isEqualTo(5);
        assertThat(ScoringService.safety(listings.get(10), ranks, 0).penalty()).isZero(); // weight 0 turns it off
        assertThat(worst.notes().getFirst()).contains("100 violent crimes", "within 400 m");

        double before = scoring.score(listings.get(10), s).score();
        assertThat(scoring.score(listings.get(10), s, ranks).score()).isEqualTo(before - 5);
    }

    @Test
    void tooFewLocationsToCompare() {
        var l = base(x -> crime(x, 40.6, 50));
        var safety = ScoringService.safety(l, new int[] {50, 60}, 5);
        assertThat(safety.level()).isEqualTo("unknown");
        assertThat(safety.notes().getFirst()).contains("50 violent crimes");
    }
}
