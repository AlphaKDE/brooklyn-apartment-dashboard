"""Normalize street addresses so listings can be matched to building lists."""
from __future__ import annotations

import re

SUFFIXES = {
    "STREET": "ST", "ST": "ST", "AVENUE": "AVE", "AVE": "AVE", "AV": "AVE",
    "PLACE": "PL", "PL": "PL", "ROAD": "RD", "RD": "RD", "BOULEVARD": "BLVD",
    "BLVD": "BLVD", "PARKWAY": "PKWY", "PKWY": "PKWY", "COURT": "CT", "CT": "CT",
    "DRIVE": "DR", "DR": "DR", "LANE": "LN", "LN": "LN", "TERRACE": "TER",
    "TER": "TER", "PLAZA": "PLZ", "PLZ": "PLZ", "SQUARE": "SQ", "SQ": "SQ",
    "WAY": "WAY", "ROW": "ROW", "WALK": "WALK", "HIGHWAY": "HWY", "HWY": "HWY",
    "SLIP": "SLIP", "LOOP": "LOOP", "CIRCLE": "CIR",
}
DIRECTIONS = {"EAST": "E", "E": "E", "WEST": "W", "W": "W", "NORTH": "N", "N": "N", "SOUTH": "S", "S": "S"}
_UNIT = re.compile(r"\s*(#|\bAPT\b|\bUNIT\b|\bSUITE\b|\bFL\b|\bPH\b).*$", re.IGNORECASE)
_ORDINAL = re.compile(r"^(\d+)(ST|ND|RD|TH)$")


def normalize(address: str) -> str | None:
    """'123 East 18th Street, Apt 4B, Brooklyn' -> '123 E 18 ST'. None if no house number."""
    if not address:
        return None
    first = address.split(",")[0].upper()
    first = _UNIT.sub("", first)
    first = re.sub(r"[.]", "", first)
    tokens = first.split()
    if not tokens or not re.match(r"^\d+(-\d+)?[A-Z]?$", tokens[0]):
        return None
    out = [tokens[0]]
    for i, t in enumerate(tokens[1:], start=1):
        m = _ORDINAL.match(t)
        if m:
            out.append(m.group(1))
        elif t in DIRECTIONS and i == 1 and len(tokens) > 2 and not (
            len(tokens) == 3 and tokens[2] in SUFFIXES
        ):  # "5 West St" is West Street, "5 West 4th St" is W 4 St
            out.append(DIRECTIONS[t])
        elif t in SUFFIXES and i == len(tokens) - 1:
            out.append(SUFFIXES[t])
        else:
            out.append(t)
    return " ".join(out)
