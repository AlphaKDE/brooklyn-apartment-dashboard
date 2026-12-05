"""Smoke test: the Streamlit app renders every tab without raising."""
from conftest import ROOT
from streamlit.testing.v1 import AppTest


def test_app_renders(tmp_path, monkeypatch):
    monkeypatch.setenv("APTDASH_DB", str(tmp_path / "app.sqlite3"))
    at = AppTest.from_file(str(ROOT / "app.py"), default_timeout=30).run()
    assert not at.exception
    assert [t.label for t in at.tabs] == ["Listings", "Lotteries", "Roommates", "Data sources"]


def test_app_with_listings(tmp_path, monkeypatch):
    from aptdash import db, pipeline

    path = tmp_path / "app.sqlite3"
    monkeypatch.setenv("APTDASH_DB", str(path))
    conn = db.connect(path)
    geo = {"lat": 40.6745, "lon": -73.9560, "borough": "Brooklyn", "neighborhood": "Crown Heights"}
    pipeline.ingest([
        {"address": "1000 Bergen Street #4B", "price": 5200, "beds": 2, "washer_dryer": True, "gym": True},
        {"address": "1 Far Away St", "price": 9000, "beds": 2},
    ], conn, lambda a: geo)
    at = AppTest.from_file(str(ROOT / "app.py"), default_timeout=30).run()
    assert not at.exception
    metrics = {m.label: m.value for m in at.metric}
    assert metrics["Listings passing filters"] == "1"
