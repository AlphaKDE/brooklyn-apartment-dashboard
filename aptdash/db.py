"""SQLite storage for listings, roommate candidates, settings and caches."""
from __future__ import annotations

import json
import os
import sqlite3
from dataclasses import asdict
from pathlib import Path

from . import config
from .config import Settings

SCHEMA = """
CREATE TABLE IF NOT EXISTS listings (
    id INTEGER PRIMARY KEY,
    address TEXT NOT NULL,
    unit_key TEXT NOT NULL UNIQUE,
    price INTEGER,
    beds REAL,
    baths REAL,
    url TEXT,
    source TEXT,
    borough TEXT,
    neighborhood TEXT,
    lat REAL,
    lon REAL,
    commute_min REAL,
    commute_via TEXT,
    washer_dryer INTEGER,
    wd_confirmed INTEGER DEFAULT 0,
    gym INTEGER, doorman INTEGER, new_dev INTEGER, roof INTEGER,
    no_fee INTEGER, concession INTEGER,
    stabilized INTEGER DEFAULT 0,
    lottery INTEGER DEFAULT 0,
    status TEXT DEFAULT 'new',
    notes TEXT DEFAULT '',
    raw TEXT,
    first_seen TEXT DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE IF NOT EXISTS roommates (
    id INTEGER PRIMARY KEY,
    name TEXT NOT NULL,
    contact TEXT,
    budget INTEGER,
    move_date TEXT,
    status TEXT DEFAULT 'lead',
    notes TEXT DEFAULT ''
);
CREATE TABLE IF NOT EXISTS stabilized_buildings (key TEXT PRIMARY KEY, borough TEXT);
CREATE TABLE IF NOT EXISTS geocache (address TEXT PRIMARY KEY, payload TEXT);
CREATE TABLE IF NOT EXISTS settings (id INTEGER PRIMARY KEY CHECK (id = 1), payload TEXT);
"""

LISTING_COLS = [
    "address", "unit_key", "price", "beds", "baths", "url", "source", "borough",
    "neighborhood", "lat", "lon", "commute_min", "commute_via", "washer_dryer",
    "gym", "doorman", "new_dev", "roof", "no_fee", "concession", "stabilized", "lottery", "raw",
]


def connect(path: str | Path | None = None) -> sqlite3.Connection:
    path = path or os.getenv("APTDASH_DB") or config.DB_PATH
    Path(path).parent.mkdir(parents=True, exist_ok=True)
    conn = sqlite3.connect(path, check_same_thread=False)
    conn.row_factory = sqlite3.Row
    conn.executescript(SCHEMA)
    return conn


def unit_key(address: str) -> str:
    return " ".join(address.lower().replace(",", " ").split())


def upsert_listing(conn: sqlite3.Connection, item: dict) -> bool:
    """Insert a new listing or refresh price/features. Returns True when new.

    User-edited fields (status, notes, wd_confirmed) are never overwritten.
    """
    row = {c: item.get(c) for c in LISTING_COLS}
    row["unit_key"] = unit_key(item["address"])
    exists = conn.execute("SELECT 1 FROM listings WHERE unit_key = ?", (row["unit_key"],)).fetchone()
    cols = ", ".join(row)
    marks = ", ".join("?" for _ in row)
    updates = ", ".join(f"{c} = COALESCE(excluded.{c}, {c})" for c in row if c != "unit_key")
    conn.execute(
        f"INSERT INTO listings ({cols}) VALUES ({marks}) ON CONFLICT(unit_key) DO UPDATE SET {updates}",
        list(row.values()),
    )
    conn.commit()
    return exists is None


def update_listing(conn: sqlite3.Connection, listing_id: int, **fields) -> None:
    allowed = set(LISTING_COLS) | {"status", "notes", "wd_confirmed"}
    fields = {k: v for k, v in fields.items() if k in allowed}
    if not fields:
        return
    sets = ", ".join(f"{k} = ?" for k in fields)
    conn.execute(f"UPDATE listings SET {sets} WHERE id = ?", [*fields.values(), listing_id])
    conn.commit()


def all_listings(conn: sqlite3.Connection) -> list[dict]:
    return [dict(r) for r in conn.execute("SELECT * FROM listings ORDER BY first_seen DESC")]


def load_settings(conn: sqlite3.Connection) -> Settings:
    row = conn.execute("SELECT payload FROM settings WHERE id = 1").fetchone()
    if not row:
        return Settings()
    data = json.loads(row["payload"])
    data["move_window"] = tuple(data.get("move_window", Settings().move_window))
    return Settings(**{k: v for k, v in data.items() if k in Settings.__dataclass_fields__})


def save_settings(conn: sqlite3.Connection, s: Settings) -> None:
    conn.execute(
        "INSERT INTO settings (id, payload) VALUES (1, ?) ON CONFLICT(id) DO UPDATE SET payload = excluded.payload",
        (json.dumps(asdict(s)),),
    )
    conn.commit()


def cached_geocode(conn: sqlite3.Connection, address: str, fn) -> dict | None:
    row = conn.execute("SELECT payload FROM geocache WHERE address = ?", (address,)).fetchone()
    if row:
        return json.loads(row["payload"])
    result = fn(address)
    conn.execute("INSERT OR REPLACE INTO geocache VALUES (?, ?)", (address, json.dumps(result)))
    conn.commit()
    return result


def replace_stabilized(conn: sqlite3.Connection, borough: str, keys: set[str]) -> None:
    conn.execute("DELETE FROM stabilized_buildings WHERE borough = ?", (borough,))
    conn.executemany("INSERT OR IGNORE INTO stabilized_buildings VALUES (?, ?)", [(k, borough) for k in keys])
    conn.commit()


def stabilized_keys(conn: sqlite3.Connection) -> set[str]:
    return {r["key"] for r in conn.execute("SELECT key FROM stabilized_buildings")}
