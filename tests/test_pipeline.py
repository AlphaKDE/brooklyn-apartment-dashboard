from aptdash import db, pipeline

GEO = {
    "1000 Bergen Street #4B, New York, NY": {"lat": 40.6745, "lon": -73.9560, "borough": "Brooklyn", "neighborhood": "Crown Heights"},
}


def fake_geocode(addr):
    return GEO.get(addr)


def test_ingest_enriches_and_dedupes(tmp_path):
    conn = db.connect(tmp_path / "t.sqlite3")
    db.replace_stabilized(conn, "Brooklyn", {"1000 BERGEN ST"})
    item = {"address": "1000 Bergen Street #4B", "price": 5200, "beds": 2, "source": "streeteasy"}
    assert pipeline.ingest([item], conn, fake_geocode) == (1, 0)
    assert pipeline.ingest([{**item, "price": 5100}], conn, fake_geocode) == (0, 1)
    rows = db.all_listings(conn)
    assert len(rows) == 1
    r = rows[0]
    assert r["price"] == 5100 and r["stabilized"] == 1 and r["borough"] == "Brooklyn"
    assert r["commute_min"] and r["commute_min"] < 40


def test_user_edits_survive_reingest(tmp_path):
    conn = db.connect(tmp_path / "t.sqlite3")
    item = {"address": "9 Clark St", "price": 3000, "beds": 0}
    pipeline.ingest([item], conn, lambda a: None)
    lid = db.all_listings(conn)[0]["id"]
    db.update_listing(conn, lid, status="touring", notes="great light")
    pipeline.ingest([item], conn, lambda a: None)
    r = db.all_listings(conn)[0]
    assert r["status"] == "touring" and r["notes"] == "great light"


def test_geocode_failure_keeps_listing(tmp_path):
    conn = db.connect(tmp_path / "t.sqlite3")

    def boom(_):
        raise ConnectionError("offline")

    assert pipeline.ingest([{"address": "1 Main St", "price": 4000, "beds": 2}], conn, boom) == (1, 0)


def test_settings_roundtrip(tmp_path):
    conn = db.connect(tmp_path / "t.sqlite3")
    s = db.load_settings(conn)
    s.annual_income = 100_000
    db.save_settings(conn, s)
    assert db.load_settings(conn).annual_income == 100_000
