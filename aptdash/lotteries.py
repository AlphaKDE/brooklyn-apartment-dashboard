"""Open Housing Connect lotteries from NYC Open Data, with income eligibility.

Dataset: "Advertised Lotteries on Housing Connect by Lottery" (vy5i-a666)
https://data.cityofnewyork.us/d/vy5i-a666
"""
from __future__ import annotations

from datetime import date

import requests

from .config import AMI_100, AMI_CATEGORIES

DATASET_URL = "https://data.cityofnewyork.us/resource/vy5i-a666.json"
DETAILS_URL = "https://housingconnect.nyc.gov/PublicWeb/details/{lottery_id}"


def fetch_open(today: date | None = None, session: requests.Session | None = None) -> list[dict]:
    today = today or date.today()
    http = session or requests
    resp = http.get(
        DATASET_URL,
        params={"$limit": 5000, "$where": f"lottery_end_date >= '{today.isoformat()}'"},
        timeout=30,
    )
    resp.raise_for_status()
    return resp.json()


def ami_percent(income: int, household_size: int = 1) -> float:
    base = AMI_100.get(household_size) or AMI_100[max(AMI_100)]
    return 100.0 * income / base


def ami_category(income: int, household_size: int = 1) -> str:
    pct = ami_percent(income, household_size)
    for name, upper in AMI_CATEGORIES:
        if pct <= upper:
            return name
    return "above"


def _num(v) -> float:
    try:
        return float(v)
    except (TypeError, ValueError):
        return 0.0


def annotate(rows: list[dict], income: int | None, household_size: int = 1,
             boroughs: list[str] | None = None) -> list[dict]:
    """Add eligibility, link and studio/1BR flags; keep only wanted boroughs."""
    cat = ami_category(income, household_size) if income else None
    wanted = {b.lower() for b in boroughs} if boroughs else None
    out = []
    for r in rows:
        if wanted and (r.get("borough") or "").strip().lower() not in wanted:
            continue
        units_in_cat = _num(r.get(f"applied_income_ami_{cat}")) if cat else None
        out.append({
            "lottery_id": r.get("lottery_id"),
            "name": (r.get("lottery_name") or "").strip(),
            "borough": (r.get("borough") or "").strip(),
            "postcode": r.get("postcode"),
            "status": (r.get("lottery_status") or "").strip(),
            "deadline": (r.get("lottery_end_date") or "")[:10],
            "units": int(_num(r.get("unit_count"))),
            "studios": int(_num(r.get("unit_distribution_studio"))),
            "one_beds": int(_num(r.get("unit_distribution_1bed"))),
            "your_band": cat,
            "units_in_your_band": None if units_in_cat is None else int(units_in_cat),
            "eligible": None if cat is None else units_in_cat > 0,
            "lat": _num(r.get("latitude")) or None,
            "lon": _num(r.get("longitude")) or None,
            "url": DETAILS_URL.format(lottery_id=r.get("lottery_id")),
        })
    out.sort(key=lambda x: (x["eligible"] is False, x["deadline"]))
    return out
