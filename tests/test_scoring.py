from aptdash.config import Settings
from aptdash.scoring import score, your_share

S = Settings()


def base(**kw):
    item = {"price": 5000, "beds": 2, "commute_min": 20, "borough": "Brooklyn",
            "washer_dryer": True, "wd_confirmed": 1}
    item.update(kw)
    return item


def test_share_splits_by_bedrooms():
    assert your_share(5400, 2) == 2700
    assert your_share(3000, 0) == 3000
    assert your_share(None, 2) is None


def test_perfect_listing_scores_high():
    r = score(base(gym=True, doorman=True, new_dev=True, stabilized=True, no_fee=True), S)
    assert r.passes and r.score == 100


def test_price_points_scale_between_ideal_and_max():
    cheap = score(base(price=5000), S).score
    mid = score(base(price=5300), S).score
    top = score(base(price=5600), S).score
    assert cheap > mid > top
    assert score(base(price=5800), S).passes is False


def test_commute_filter_uses_tier_b_cutoff():
    assert score(base(commute_min=39), S).passes
    r = score(base(commute_min=44), S)
    assert not r.passes and "commute" in r.reasons[0]


def test_washer_dryer_unknown_is_flag_not_fail():
    r = score(base(washer_dryer=None, wd_confirmed=0), S)
    assert r.passes and "confirm washer/dryer" in r.flags
    r = score(base(washer_dryer=False, wd_confirmed=1), S)
    assert not r.passes


def test_borough_filter():
    assert not score(base(borough="Manhattan"), S).passes
    assert score(base(borough="Manhattan"), Settings(boroughs=["Brooklyn", "Manhattan"])).passes


def test_studio_uses_solo_cap():
    assert score(base(price=3300, beds=0), S).passes
    assert not score(base(price=3600, beds=0), S).passes
