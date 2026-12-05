import pytest

from aptdash.address import normalize


@pytest.mark.parametrize("raw,expected", [
    ("1000 Bergen Street #4B, Brooklyn", "1000 BERGEN ST"),
    ("123 East 18th Street, Apt 2", "123 E 18 ST"),
    ("55 Hanson Pl. Unit 2C", "55 HANSON PL"),
    ("50 Bridge Park Drive", "50 BRIDGE PARK DR"),
    ("10-12 W 4th St", "10-12 W 4 ST"),
    ("Bergen Street", None),
    ("", None),
])
def test_normalize(raw, expected):
    assert normalize(raw) == expected


def test_direction_only_when_followed_by_street():
    assert normalize("5 West St") == "5 WEST ST"
