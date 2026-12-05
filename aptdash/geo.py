"""Distance and walking-time helpers."""
from __future__ import annotations

import math

OFFICE = (40.71485, -74.01424)  # 200 West St, Manhattan
WALK_M_PER_MIN = 80.0
GRID_FACTOR = 1.3  # straight-line to street-grid distance


def haversine_m(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    r = 6_371_000.0
    p1, p2 = math.radians(lat1), math.radians(lat2)
    dp, dl = p2 - p1, math.radians(lon2 - lon1)
    a = math.sin(dp / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dl / 2) ** 2
    return 2 * r * math.asin(math.sqrt(a))


def walk_minutes(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    return haversine_m(lat1, lon1, lat2, lon2) * GRID_FACTOR / WALK_M_PER_MIN
