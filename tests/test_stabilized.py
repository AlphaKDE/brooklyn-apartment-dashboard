from conftest import FIXTURES

from aptdash.stabilized import parse_lines


def test_parse_dhcr_lines():
    keys = parse_lines((FIXTURES / "dhcr_lines.txt").read_text().splitlines())
    assert keys == {"1000 BERGEN ST", "55 HANSON PL", "123 E 18 ST", "2101 CLARENDON RD"}
