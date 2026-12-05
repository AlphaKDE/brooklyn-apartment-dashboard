"""Hard filters and the 0-100 score from the targets doc.

Points: price 35, commute 25, gym 10, luxury 10, stabilized/lottery 10,
no-fee/concession 10.
"""
from __future__ import annotations

from dataclasses import dataclass

from .config import Settings


@dataclass
class Result:
    passes: bool
    score: float
    share: float | None
    reasons: list[str]  # why it failed a hard filter
    flags: list[str]  # things to verify before touring


def your_share(price: float | None, beds: float | None) -> float | None:
    """Your share of the rent: split evenly when there are 2+ bedrooms."""
    if price is None:
        return None
    if beds and beds >= 2:
        return price / int(beds)
    return float(price)


def _linear(value: float, full_at: float, zero_at: float) -> float:
    """1.0 at or better than full_at, 0.0 at or worse than zero_at."""
    if value <= full_at:
        return 1.0
    if value >= zero_at:
        return 0.0
    return (zero_at - value) / (zero_at - full_at)


def score(listing: dict, s: Settings) -> Result:
    reasons, flags = [], []
    beds = listing.get("beds")
    share = your_share(listing.get("price"), beds)
    solo = not beds or beds < 2
    cap = s.max_solo_rent if solo else s.max_share
    ideal = min(s.ideal_share, cap)

    if share is None:
        reasons.append("no price")
    elif share > cap:
        reasons.append(f"share ${share:,.0f} over ${cap:,}")

    commute = listing.get("commute_min")
    if commute is None:
        flags.append("commute unknown")
    elif commute > s.max_commute_min:
        reasons.append(f"commute {commute:.0f} min over {s.max_commute_min:.0f}")

    borough = (listing.get("borough") or "").strip()
    if s.boroughs and borough and borough not in s.boroughs:
        reasons.append(f"{borough} not in {', '.join(s.boroughs)}")

    wd = listing.get("washer_dryer")
    if s.require_washer_dryer:
        if wd is False and listing.get("wd_confirmed"):
            reasons.append("no in-unit washer/dryer")
        elif not wd:
            flags.append("confirm washer/dryer")

    pts = 0.0
    if share is not None:
        pts += 35 * _linear(share, ideal, cap + 1)
    if commute is not None:
        pts += 25 * _linear(commute, s.full_commute_points_min, s.max_commute_min + 1)
    if listing.get("gym"):
        pts += 10
    lux = sum(bool(listing.get(k)) for k in ("doorman", "new_dev", "roof"))
    pts += min(lux, 2) * 5
    if listing.get("stabilized") or listing.get("lottery"):
        pts += 10
    if listing.get("no_fee") or listing.get("concession"):
        pts += 10

    return Result(passes=not reasons, score=round(pts, 1), share=share, reasons=reasons, flags=flags)
