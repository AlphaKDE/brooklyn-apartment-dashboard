# Brooklyn apartment dashboard

A local dashboard for a May 2027 move to Brooklyn (or Manhattan). It has a
Spring Boot API and a React frontend. It gathers listings from your StreetEasy
and Zillow alert emails, open Housing Connect lotteries, and the city's
rent-stabilized building list. It then scores each listing on rent share,
commute to 200 West St, and amenities.

## Quick start

You need Java 21 and Node 22.

```bash
# Terminal 1: API on http://localhost:8080
cd backend
export GMAIL_USER=you@gmail.com GMAIL_APP_PASSWORD="xxxx xxxx xxxx xxxx"   # optional, see below
./mvnw spring-boot:run

# Terminal 2: UI on http://localhost:5173, which proxies /api to the backend
cd frontend
npm install
npm run dev
```

### Run it in the background on Windows

```bat
scripts\build-app.cmd        :: builds UI + API into backend\app\aptdash.jar (stops the app first)
scripts\start-app.cmd        :: starts it hidden at http://localhost:8080; logs in backend\logs\aptdash.log
scripts\stop-app.cmd         :: stops it
scripts\install-startup.cmd  :: start it whenever you log in (undo: delete aptdash.vbs in shell:startup)
```

It only runs while you are logged in and the PC is awake. Pulls missed while it
was off catch up on the next run.

Your data stays in an H2 file database at `backend/data/aptdash.mv.db`, which
git ignores. That includes listings, roommates, settings and your income.

## Layout

```
backend/   Spring Boot 4, Java 21, JPA + H2
  service/   CommuteService, ScoringService, LotteryService, GeocodeService,
             ListingEmailParser, MailImportService, StabilizedService, IngestService
  web/       REST controllers under /api
  tools/     StationTimesBuilder (rebuilds the commute table from MTA GTFS)
frontend/  React 19 + TypeScript + Vite, react-leaflet map, Vitest tests
```

## API

| Method | Path | What it does |
| --- | --- | --- |
| GET / PUT | `/api/settings` | Search targets: budget, commute, boroughs, washer/dryer, income |
| GET | `/api/listings` | Listings with score, pass/fail, your share, commute tier, reasons and flags |
| POST | `/api/listings` | Adds a listing by hand; amenities are detected from the description |
| PATCH | `/api/listings/{id}` | Updates `status`, `notes`, `washerDryer` (`yes`/`no`/`unknown`) or `gym` |
| GET | `/api/lotteries?refresh=` | Open Housing Connect lotteries with your AMI band and eligibility |
| GET / POST / PUT / DELETE | `/api/roommates` | Roommate tracker |
| GET | `/api/import/status` | Whether Gmail is configured, and how many stabilized buildings are loaded |
| POST | `/api/import/gmail?since=YYYY-MM-DD` | Pulls alert emails over IMAP, read-only |
| POST | `/api/import/eml` | Uploads saved `.eml` files (multipart field `files`) |
| POST | `/api/import/stabilized/{borough}` | Downloads and parses the DHCR building PDF |

When an upstream site (city data, Gmail) fails, the API returns 502 with
`{"error": "..."}`.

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

`backend/src/main/resources/station_times.csv` holds the weekday 7 to 10 AM
travel time from every subway station to 200 West St, egress walk included. It
is built from the MTA static GTFS feed with a reverse Dijkstra over station and
route states:

- Boarding costs half the route's AM headway.
- Riding uses the median scheduled time between consecutive stops.
- Transfers between station complexes use `transfers.txt`.

A listing's commute is the best (walk to a station within 1.2 km) + (that
station's time). Rebuild it when the MTA publishes a new schedule:

```bash
curl -o /tmp/gtfs.zip https://rrgtfsfeeds.s3.amazonaws.com/gtfs_subway.zip
cd backend && ./mvnw -q compile
java -cp target/classes dev.alphakde.aptdash.tools.StationTimesBuilder /tmp/gtfs.zip src/main/resources/station_times.csv
```

These are estimates, typically within about 5 minutes. Check finalists in
Google Maps.

## Gmail alerts

1. Turn on 2-step verification, then create an app password at https://myaccount.google.com/apppasswords.
2. Export `GMAIL_USER` and `GMAIL_APP_PASSWORD` before starting the backend.
3. In Data sources, click "Pull StreetEasy / Zillow alerts".

The inbox is opened read-only, and only mail from streeteasy.com and
zillow.com is read. The dashboard never scrapes the sites, because
StreetEasy's terms forbid it.

## Known limits

- The alert-email parser was written against sample emails. If real
  StreetEasy or Zillow emails parse poorly, add one to
  `backend/src/test/resources/fixtures/` and extend `ListingEmailParser`.
- The rent-stabilized PDF parser expects rows that start with ZIP then
  building number. Check it against the real file once it's loaded: the Data
  sources tab shows the building count.
- A building on the stabilized list has at least one stabilized unit. That
  doesn't mean the listed unit is one, so ask the landlord.
- Geocoding uses NYC Planning Labs GeoSearch, which is free and needs no key.

## Development

```bash
cd backend && ./mvnw verify                                       # JUnit 5: unit, MockMvc, JPA
cd frontend && npm run typecheck && npm test && npm run build     # Vitest + Testing Library
```

CI runs both on every push and pull request.
