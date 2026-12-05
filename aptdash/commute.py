"""Estimate door-to-door AM commute to the office from any point in NYC."""
from __future__ import annotations

import csv
from dataclasses import dataclass
from functools import lru_cache
from pathlib import Path

from .config import STATION_TIMES_CSV
from .geo import OFFICE, haversine_m, walk_minutes

ACCESS_RADIUS_M = 1_200


@dataclass(frozen=True)
class Station:
    station_id: str
    name: str
    lat: float
    lon: float
    routes: str
    minutes: float


@dataclass(frozen=True)
class Commute:
    minutes: float
    via: str  # station + routes, or "walk"


@lru_cache(maxsize=4)
def load_stations(path: str | Path = STATION_TIMES_CSV) -> tuple[Station, ...]:
    with open(path, newline="") as fh:
        return tuple(
            Station(r["station_id"], r["name"], float(r["lat"]), float(r["lon"]), r["routes"], float(r["minutes"]))
            for r in csv.DictReader(fh)
        )


def estimate(lat: float, lon: float, stations=None) -> Commute | None:
    stations = stations if stations is not None else load_stations()
    best = Commute(walk_minutes(lat, lon, *OFFICE), "walk")
    for s in stations:
        if haversine_m(lat, lon, s.lat, s.lon) > ACCESS_RADIUS_M:
            continue
        total = walk_minutes(lat, lon, s.lat, s.lon) + s.minutes
        if total < best.minutes:
            best = Commute(total, f"{s.name} ({s.routes})")
    if best.via == "walk" and best.minutes > 60:
        return None  # nowhere near a station
    return Commute(round(best.minutes, 1), best.via)


def tier(minutes: float | None) -> str:
    if minutes is None:
        return "?"
    if minutes < 30:
        return "A"
    if minutes <= 40:
        return "B"
    if minutes <= 45:
        return "C"
    return "out"
