"""Geocode NYC addresses with NYC Planning Labs GeoSearch (free, no API key)."""
from __future__ import annotations

import requests

GEOSEARCH_URL = "https://geosearch.planninglabs.nyc/v2/search"


def geocode(address: str, session: requests.Session | None = None) -> dict | None:
    """Return {lat, lon, borough, neighborhood, label} or None."""
    http = session or requests
    resp = http.get(GEOSEARCH_URL, params={"text": address, "size": 1}, timeout=15)
    resp.raise_for_status()
    feats = resp.json().get("features") or []
    if not feats:
        return None
    f = feats[0]
    lon, lat = f["geometry"]["coordinates"]
    p = f.get("properties", {})
    return {
        "lat": lat,
        "lon": lon,
        "borough": p.get("borough"),
        "neighborhood": p.get("neighbourhood") or p.get("locality"),
        "label": p.get("label"),
    }
