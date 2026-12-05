"""Search settings. Personal values (income, credentials) live in the local
database or .env, never in the repo."""
from __future__ import annotations

from dataclasses import dataclass, field
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DATA_DIR = ROOT / "data"
STATION_TIMES_CSV = DATA_DIR / "station_times.csv"
DB_PATH = DATA_DIR / "aptdash.sqlite3"

# 2026 NYC 100% AMI by household size (HPD). Update yearly:
# https://www.nyc.gov/site/hpd/services-and-information/area-median-income.page
AMI_100 = {1: 118_800, 2: 135_700}

# HPD income categories, as % of AMI (upper bounds, inclusive).
AMI_CATEGORIES = [
    ("ext_low", 30),
    ("very_low", 50),
    ("low", 80),
    ("moderate", 120),
    ("middle", 165),
    ("above", 10_000),
]


@dataclass
class Settings:
    ideal_share: int = 2_500
    max_share: int = 2_800
    max_solo_rent: int = 3_400  # for studios / lotteries without a roommate
    max_commute_min: float = 40.0  # Tier A + B
    full_commute_points_min: float = 20.0
    boroughs: list[str] = field(default_factory=lambda: ["Brooklyn"])
    require_washer_dryer: bool = True
    annual_income: int | None = None
    household_size: int = 1
    move_window: tuple[str, str] = ("2027-04-01", "2027-05-31")
