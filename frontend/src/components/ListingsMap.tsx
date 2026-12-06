import { CircleMarker, MapContainer, Popup, TileLayer } from "react-leaflet";
import { money, type ListingView } from "../api";

// Same hues as the --color-good / --color-primary tokens; Leaflet paths need literal colors.
const PASS = "#15803d";
const FAIL = "#94a3b8";
const OFFICE = "#1e40af";

export default function ListingsMap({ rows }: { rows: ListingView[] }) {
  const pts = rows.filter((r) => r.listing.lat != null && r.listing.lon != null);
  return (
    <div className="card map-card">
      <header>
        <h3>Map <span className="small">({pts.length} listings)</span></h3>
        <div className="legend" aria-hidden="true">
          <span><i style={{ background: PASS }} />Passes filters</span>
          <span><i style={{ background: FAIL }} />Fails a filter</span>
          <span><i style={{ background: OFFICE }} />200 West St</span>
          <span>Bigger dot = higher score</span>
        </div>
      </header>
      <MapContainer center={[40.69, -73.97]} zoom={12} className="map">
        <TileLayer
          attribution='&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors'
          url="https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png"
        />
        <CircleMarker center={[40.71485, -74.01424]} radius={8} pathOptions={{ color: OFFICE, fillColor: OFFICE, fillOpacity: 0.9 }}>
          <Popup>200 West St (office)</Popup>
        </CircleMarker>
        {pts.map((r) => {
          const color = r.passes ? PASS : FAIL;
          return (
            <CircleMarker
              key={r.listing.id}
              center={[r.listing.lat!, r.listing.lon!]}
              radius={5 + r.score / 12}
              pathOptions={{ color, fillColor: color, fillOpacity: 0.45, weight: 2 }}
            >
              <Popup>
                <strong>{r.listing.address}</strong>
                <br />
                {r.listing.neighborhood}
                <br />
                {money(r.listing.price)} · your share {money(r.share)}
                <br />
                Score {r.score.toFixed(1)} · {r.listing.commuteMin != null ? `${Math.round(r.listing.commuteMin)} min` : "commute ?"}
              </Popup>
            </CircleMarker>
          );
        })}
      </MapContainer>
    </div>
  );
}
