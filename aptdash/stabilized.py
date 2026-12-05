"""Load the DHCR list of buildings with rent-stabilized units.

The Rent Guidelines Board republishes the list each year as PDFs, sorted by
ZIP, street, then building number:
https://rentguidelinesboard.cityofnewyork.us/resources/rent-stabilized-building-lists/

A listed building has at least one stabilized unit; it does not mean every
apartment in it is stabilized. Treat a match as "ask the landlord".
"""
from __future__ import annotations

import re
import sys
from collections.abc import Iterable

from .address import SUFFIXES, normalize

PDF_URLS = {
    "Brooklyn": "https://rentguidelinesboard.cityofnewyork.us/wp-content/uploads/2026/11/2025-DHCR-Bldg-File-Brooklyn.pdf",
    "Manhattan": "https://rentguidelinesboard.cityofnewyork.us/wp-content/uploads/2026/11/2025-DHCR-Bldg-File-Manhattan.pdf",
}

_ROW = re.compile(r"^(?P<zip>1\d{4})\s+(?P<num>\d+(?:-\d+)?[A-Z]?)\s+(?:TO\s+\d+\S*\s+)?(?P<rest>.+)$")


def parse_lines(lines: Iterable[str]) -> set[str]:
    """Pull normalized '<number> <street>' keys out of PDF text lines.

    Each row starts with ZIP and building number; the street name runs until
    its suffix (ST, AVE, ...) or until a numbered street ends. Anything after
    that (status flags, second address) is ignored.
    """
    keys: set[str] = set()
    for raw in lines:
        m = _ROW.match(raw.strip().upper())
        if not m:
            continue
        street: list[str] = []
        for tok in m.group("rest").split():
            street.append(tok)
            if tok.rstrip(".,") in SUFFIXES and len(street) > 1:
                break
        else:
            street = street[:4]
        key = normalize(f"{m.group('num')} {' '.join(street)}")
        if key:
            keys.add(key)
    return keys


def parse_pdf(path: str) -> set[str]:
    import pdfplumber

    keys: set[str] = set()
    with pdfplumber.open(path) as pdf:
        for page in pdf.pages:
            keys |= parse_lines((page.extract_text() or "").splitlines())
    return keys


def download(borough: str, dest: str) -> str:
    import requests

    resp = requests.get(PDF_URLS[borough], timeout=120)
    resp.raise_for_status()
    with open(dest, "wb") as fh:
        fh.write(resp.content)
    return dest


if __name__ == "__main__":  # python -m aptdash.stabilized some.pdf  -> sanity check the parser
    found = parse_pdf(sys.argv[1])
    print(f"{len(found)} buildings parsed; sample:", sorted(found)[:15])
