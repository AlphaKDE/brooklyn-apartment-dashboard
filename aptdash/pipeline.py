"""Glue: enrich raw listings with location, commute and stabilized status, then store."""
from __future__ import annotations

import sqlite3
from collections.abc import Callable, Iterable

from . import commute, db
from .address import normalize
from .geocode import geocode

BOROUGH_HINT = {"Brooklyn": "Brooklyn, NY", "Manhattan": "New York, NY"}


def enrich(item: dict, conn: sqlite3.Connection, geocoder: Callable[[str], dict | None] = geocode,
           stabilized: set[str] | None = None) -> dict:
    item = dict(item)
    query = item["address"] if "," in item["address"] else f"{item['address']}, New York, NY"
    try:
        geo = db.cached_geocode(conn, query, geocoder)
    except Exception:  # network trouble: keep the listing, flag it in the UI
        geo = None
    if geo:
        item.update(lat=geo["lat"], lon=geo["lon"],
                    borough=item.get("borough") or geo.get("borough"),
                    neighborhood=item.get("neighborhood") or geo.get("neighborhood"))
        c = commute.estimate(geo["lat"], geo["lon"])
        if c:
            item.update(commute_min=c.minutes, commute_via=c.via)
    keys = stabilized if stabilized is not None else db.stabilized_keys(conn)
    key = normalize(item["address"])
    if key:  # normalize() drops the unit, so this is the building
        item["stabilized"] = int(key in keys)
    return item


def ingest(items: Iterable[dict], conn: sqlite3.Connection, geocoder=geocode) -> tuple[int, int]:
    """Store listings. Returns (new, updated)."""
    keys = db.stabilized_keys(conn)
    new = updated = 0
    for it in items:
        if not it.get("address"):
            continue
        if db.upsert_listing(conn, enrich(it, conn, geocoder, keys)):
            new += 1
        else:
            updated += 1
    return new, updated


def rematch_stabilized(conn: sqlite3.Connection) -> int:
    keys = db.stabilized_keys(conn)
    hits = 0
    for row in db.all_listings(conn):
        key = normalize(row["address"])
        flag = int(bool(key) and key in keys)
        hits += flag
        db.update_listing(conn, row["id"], stabilized=flag)
    return hits
