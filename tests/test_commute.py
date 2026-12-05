from aptdash import commute
from aptdash.config import STATION_TIMES_CSV


def test_station_table_is_sane():
    stations = {s.name + " " + s.routes: s.minutes for s in commute.load_stations(STATION_TIMES_CSV)}
    assert stations["Chambers St 1 2 3"] < 10
    assert 15 < stations["Jay St-MetroTech A C F FX"] < 25
    assert len(stations) > 400


def test_estimates_by_neighborhood():
    # (lat, lon) -> expected tier
    cases = {
        "Brooklyn Heights": ((40.6960, -73.9937), "A"),
        "Crown Heights (Franklin Av)": ((40.6745, -73.9560), {"A", "B"}),
        "Bushwick (Myrtle-Wyckoff)": ((40.6995, -73.9116), {"B", "C"}),
        "Coney Island": ((40.5755, -73.9810), {"out"}),
    }
    for name, ((lat, lon), want) in cases.items():
        c = commute.estimate(lat, lon)
        assert c is not None, name
        assert commute.tier(c.minutes) in (want if isinstance(want, set) else {want}), (name, c)


def test_next_door_is_a_walk():
    c = commute.estimate(40.7140, -74.0130)
    assert c.minutes < 6
