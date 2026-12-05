from conftest import FIXTURES

from aptdash import listings


def test_parse_streeteasy_alert(tmp_path):
    (tmp_path / "a.eml").write_bytes((FIXTURES / "streeteasy_alert.eml").read_bytes())
    found = listings.from_eml_dir(tmp_path)
    by_addr = {f["address"]: f for f in found}
    assert set(by_addr) == {"1000 Bergen Street #4B", "55 Hanson Place #2C", "50 Bridge Park Drive #12A"}

    bergen = by_addr["1000 Bergen Street #4B"]
    assert bergen["price"] == 5200 and bergen["beds"] == 2
    assert bergen["washer_dryer"] and bergen["gym"] and bergen["no_fee"]

    hanson = by_addr["55 Hanson Place #2C"]
    assert hanson["beds"] == 0 and hanson["concession"] and hanson["doorman"]
    assert all(f["source"] == "streeteasy" for f in found)


def test_ignores_unrelated_senders(tmp_path):
    raw = (FIXTURES / "streeteasy_alert.eml").read_text().replace("streeteasy.com>", "example.org>")
    raw = raw.replace("StreetEasy", "Someone").replace("Subject: 3 new rentals", "Subject: hi")
    (tmp_path / "b.eml").write_text(raw)
    assert listings.from_eml_dir(tmp_path) == []


def test_parse_card_price_formats():
    assert listings.parse_card("$4500 2 bd 1 ba 12 Main St")["price"] == 4500
    assert listings.parse_card("Studio $2,950 9 Clark St")["beds"] == 0
