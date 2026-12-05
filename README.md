# Brooklyn apartment dashboard

A local Streamlit dashboard for a May 2027 move to Brooklyn (or Manhattan). It
gathers listings from your StreetEasy and Zillow alert emails, open Housing
Connect lotteries, and the city's rent-stabilized building list. It then
scores each listing on rent share, commute to 200 West St, and amenities.

## Quick start

```bash
python -m venv .venv && source .venv/bin/activate
pip install -r requirements.txt
cp .env.example .env    # optional: Gmail address + app password for alert emails
streamlit run app.py
```

Open http://localhost:8501. Your data stays in `data/aptdash.sqlite3`, which
git ignores. That includes listings, roommates, settings and your income.

## Tabs

| Tab | What it does |
| --- | --- |
| Listings | Shows listings that pass the hard filters, ranked by score, on a map. Lets you set a listing's status (new, contacted, touring, applied, passed), confirm its washer/dryer, and add notes. |
| Lotteries | Loads open Housing Connect lotteries from NYC Open Data (`vy5i-a666`) and shows the ones with units in your AMI band. Enter your income in the sidebar for this. |
| Roommates | An editable table for tracking roommate candidates. |
| Data sources | Pulls alert emails from Gmail over IMAP, imports `.eml` files from `data/inbox/`, adds a listing by hand, and downloads the rent-stabilized building lists. |

## Scoring (0 to 100)

Hard filters:
- Your share is at or under the max share. Rent is split evenly across bedrooms when there are 2 or more.
- Studios and 1BRs must be at or under the max solo rent.
- The commute is at or under the max (default 40 min, which covers Tier A and B).
- The listing is in a chosen borough.
- In-unit washer/dryer: if unknown, the listing is flagged "confirm" rather than dropped.

Points:

| Factor | Points |
| --- | --- |
| Price (full at the ideal share, falling to zero at the max) | 35 |
| Commute (full at 20 min, falling to zero at the max) | 25 |
| Gym | 10 |
| Luxury signals (doorman, new development, roof deck; 5 points each, up to 2) | 10 |
| Rent-stabilized building or lottery | 10 |
| No fee or a free-months concession | 10 |

## Commute model

`data/station_times.csv` holds the weekday 7 to 10 AM travel time from every
subway station to 200 West St, egress walk included. It is built from the MTA
static GTFS feed with a reverse Dijkstra over station and route states:

- Boarding costs half the route's AM headway.
- Riding uses the median scheduled time between consecutive stops.
- Transfers between station complexes use `transfers.txt`.

A listing's commute is the best (walk to a station within 1.2 km) + (that
station's time). Rebuild it when the MTA publishes a new schedule:

```bash
curl -o /tmp/gtfs.zip https://rrgtfsfeeds.s3.amazonaws.com/gtfs_subway.zip
python scripts/build_station_times.py /tmp/gtfs.zip data/station_times.csv
```

These are estimates, typically within about 5 minutes. Check finalists in
Google Maps.

## Gmail alerts

1. Turn on 2-step verification, then create an app password at https://myaccount.google.com/apppasswords.
2. Put `GMAIL_USER` and `GMAIL_APP_PASSWORD` in `.env`.
3. In Data sources, click "Pull StreetEasy / Zillow alerts".

The dashboard opens the inbox read-only and reads only mail from
streeteasy.com and zillow.com. It never scrapes the sites, because
StreetEasy's terms forbid it.

## Known limits

- The alert-email parser was written against sample emails. If real
  StreetEasy or Zillow emails parse poorly, save one as `.eml` into
  `tests/fixtures/` and extend `aptdash/listings.py`.
- The rent-stabilized PDF parser expects rows that start with ZIP then
  building number. Check it against the real file with
  `python -m aptdash.stabilized /tmp/dhcr-Brooklyn.pdf`.
- A building on the stabilized list has at least one stabilized unit. That
  doesn't mean the listed unit is one, so ask the landlord.
- Geocoding uses NYC Planning Labs GeoSearch, which is free and needs no key.

## Development

```bash
pip install -r requirements-dev.txt
ruff check . && pytest -q
```

CI runs both on every push and pull request.
