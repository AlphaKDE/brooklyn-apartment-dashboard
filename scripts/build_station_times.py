"""Precompute weekday AM-peak subway travel time from every station to the office.

Usage:
    python scripts/build_station_times.py path/to/gtfs_subway.zip data/station_times.csv

The MTA static subway feed is at https://rrgtfsfeeds.s3.amazonaws.com/gtfs_subway.zip

Model (reverse multi-source Dijkstra):
  * a "station" state is standing in a station complex (parent station);
  * a "ride" state (station, route) is sitting on a train of that route;
  * boarding costs half the route's AM-peak headway (average wait);
  * riding uses the median scheduled time between consecutive stops;
  * transfers between different complexes use transfers.txt min_transfer_time;
  * egress is walking from a station near the office to the office.
"""
from __future__ import annotations

import csv
import heapq
import io
import statistics
import sys
import zipfile
from collections import defaultdict
from itertools import pairwise

sys.path.insert(0, __file__.rsplit("/scripts/", 1)[0])
from aptdash.geo import OFFICE, haversine_m, walk_minutes

AM_START, AM_END = 7 * 3600, 10 * 3600
EGRESS_RADIUS_M = 1000


def _secs(t: str) -> int:
    h, m, s = (int(x) for x in t.split(":"))
    return h * 3600 + m * 60 + s


def _read(z: zipfile.ZipFile, name: str):
    with z.open(name) as fh:
        yield from csv.DictReader(io.TextIOWrapper(fh, encoding="utf-8-sig"))


def build(gtfs_zip: str):
    z = zipfile.ZipFile(gtfs_zip)
    stations, parent = {}, {}
    for s in _read(z, "stops.txt"):
        if s["location_type"] == "1":
            stations[s["stop_id"]] = (s["stop_name"], float(s["stop_lat"]), float(s["stop_lon"]))
        parent[s["stop_id"]] = s["parent_station"] or s["stop_id"]

    weekday = {c["service_id"] for c in _read(z, "calendar.txt") if c["monday"] == "1"}
    trip_route = {
        t["trip_id"]: (t["route_id"], t["direction_id"])
        for t in _read(z, "trips.txt")
        if t["service_id"] in weekday
    }

    by_trip = defaultdict(list)
    for st in _read(z, "stop_times.txt"):
        if st["trip_id"] in trip_route:
            by_trip[st["trip_id"]].append(
                (int(st["stop_sequence"]), parent[st["stop_id"]], _secs(st["arrival_time"]), _secs(st["departure_time"]))
            )

    edge_samples = defaultdict(list)  # (route, from, to) -> [secs]
    trips_per_dir = defaultdict(int)  # (route, dir) -> trips starting in AM window
    for trip_id, stops in by_trip.items():
        stops.sort()
        if not (AM_START <= stops[0][3] < AM_END):
            continue
        route, direction = trip_route[trip_id]
        trips_per_dir[(route, direction)] += 1
        for a, b in pairwise(stops):
            if a[1] != b[1]:
                edge_samples[(route, a[1], b[1])].append(max(b[2] - a[3], 30))

    window_min = (AM_END - AM_START) / 60
    wait = {}
    for (route, _d), n in trips_per_dir.items():
        w = min(max(window_min / n / 2, 1.5), 10.0)
        wait[route] = min(wait.get(route, 99.0), w)

    # reverse adjacency for rides: into (to, route) from (from, route)
    ride_in = defaultdict(list)
    for (route, a, b), samples in edge_samples.items():
        ride_in[(b, route)].append((a, statistics.median(samples) / 60))
    routes_at = defaultdict(set)
    for (route, a, b) in edge_samples:
        routes_at[a].add(route)
        routes_at[b].add(route)

    xfer_in = defaultdict(list)  # to_station -> [(from_station, minutes)]
    for t in _read(z, "transfers.txt"):
        a, b = parent[t["from_stop_id"]], parent[t["to_stop_id"]]
        if a != b:
            xfer_in[b].append((a, int(t["min_transfer_time"] or 180) / 60))

    dist: dict = {}
    heap = []
    for sid, (_n, lat, lon) in stations.items():
        w = walk_minutes(lat, lon, *OFFICE)
        if haversine_m(lat, lon, *OFFICE) <= EGRESS_RADIUS_M:
            heapq.heappush(heap, (w, ("S", sid)))

    while heap:
        d, node = heapq.heappop(heap)
        if node in dist:
            continue
        dist[node] = d
        if node[0] == "S":
            sid = node[1]
            for r in routes_at[sid]:
                heapq.heappush(heap, (d, ("R", sid, r)))  # alight
            for a, m in xfer_in[sid]:
                heapq.heappush(heap, (d + m, ("S", a)))
        else:
            _, sid, r = node
            heapq.heappush(heap, (d + wait.get(r, 5.0), ("S", sid)))  # board
            for a, m in ride_in[(sid, r)]:
                heapq.heappush(heap, (d + m, ("R", a, r)))

    rows = []
    for sid, (name, lat, lon) in stations.items():
        d = dist.get(("S", sid))
        if d is not None:
            rows.append({"station_id": sid, "name": name, "lat": lat, "lon": lon,
                         "routes": " ".join(sorted(routes_at[sid])), "minutes": round(d, 1)})
    rows.sort(key=lambda r: r["minutes"])
    return rows


def main(argv):
    src, out = argv[1], argv[2]
    rows = build(src)
    with open(out, "w", newline="") as fh:
        w = csv.DictWriter(fh, fieldnames=list(rows[0]))
        w.writeheader()
        w.writerows(rows)
    print(f"wrote {len(rows)} stations to {out}")


if __name__ == "__main__":
    main(sys.argv)
