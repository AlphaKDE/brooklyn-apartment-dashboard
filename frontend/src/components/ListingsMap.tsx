import { CircleMarker, MapContainer, Popup, TileLayer } from "react-leaflet";
import { money, type ListingView } from "../api";

export default function ListingsMap({ rows }: { rows: ListingView[] }) {
  const pts = rows.filter((r) => r.listing.lat != null && r.listing.lon != null);
  return (
    <MapContainer center={[40.685, -73.975]} zoom={12} className="map">
      <TileLayer
        attribution='&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors'
        url="https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png"
      />
      <CircleMarker center={[40.71485, -74.01424]} radius={7} pathOptions={{ color: "#111" }}>
        <Popup>200 West St</Popup>
      </CircleMarker>
      {pts.map((r) => (
        <CircleMarker
          key={r.listing.id}
          center={[r.listing.lat!, r.listing.lon!]}
          radius={6 + r.score / 15}
          pathOptions={{ color: r.passes ? "#1a7f37" : "#999" }}
        >
          <Popup>
            <strong>{r.listing.address}</strong>
            <br />
            {money(r.listing.price)} · score {r.score} · {r.listing.commuteMin ?? "?"} min
          </Popup>
        </CircleMarker>
      ))}
    </MapContainer>
  );
}
