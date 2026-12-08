import { useCallback, useEffect, useState } from "react";
import { api, day, money, type WatchedBuilding, type WatchUnit } from "../api";
import SafetyBadge from "./SafetyBadge";

const RECORD_LABEL = { ok: "Clean record", watch: "Some issues", bad: "Poor record", unknown: "Not checked" } as const;
const RECORD_TONE = { ok: "good", watch: "warn", bad: "bad", unknown: "" } as const;

function UnitRow({ u, since }: { u: WatchUnit; since: string }) {
  const isNew = !u.offMarket && u.firstSeen != null && u.firstSeen > since;
  return (
    <tr className={u.offMarket ? "failing" : ""}>
      <td className="addr">
        {u.url ? <a href={u.url} target="_blank" rel="noreferrer">{u.address}</a> : u.address}
        {isNew && <span className="badge good">New since starred</span>}
      </td>
      <td className="right num">{money(u.price)}</td>
      <td className="right num">{u.beds === 0 ? "studio" : u.beds ?? "?"} / {u.baths ?? "?"}</td>
      <td>{u.offMarket ? <span className="badge bad">Off market</span> : <span className="badge info">Listed</span>}</td>
      <td className="num">{day(u.firstSeen)}</td>
    </tr>
  );
}

function BuildingCard({ w, onChange }: { w: WatchedBuilding; onChange: () => void }) {
  const record = w.building;
  return (
    <article className="card card-pad watch" aria-label={w.address}>
      <header>
        <div>
          <h3>★ {w.address}</h3>
          <span className="area">{[w.neighborhood, w.borough].filter(Boolean).join(", ") || "–"} · starred {day(w.createdAt)}</span>
        </div>
        <button onClick={() => api.unwatch(w.id).then(onChange)} aria-label={`Stop watching ${w.address}`}>
          Stop watching
        </button>
      </header>
      <div className="badges">
        {w.newUnits > 0 && <span className="badge good">{w.newUnits} new since starred</span>}
        <span className="badge info">{w.onMarket} on the market</span>
        {w.stabilized && <span className="badge good">Stabilized</span>}
        {record && (
          <span className={`badge ${RECORD_TONE[record.level]}`} title={record.notes.join(" · ")}>
            {RECORD_LABEL[record.level]}
          </span>
        )}
        {w.safety && <SafetyBadge safety={w.safety} />}
        {record?.hpdUrl && (
          <a className="small" href={record.hpdUrl} target="_blank" rel="noreferrer">HPD record ↗</a>
        )}
      </div>
      <input
        key={`${w.id}-${w.notes}`}
        aria-label={`notes for ${w.address}`}
        placeholder="Why you like it, who to contact, what to ask…"
        defaultValue={w.notes}
        onBlur={(e) => e.target.value !== w.notes && api.watchNotes(w.id, e.target.value).then(onChange)}
      />
      <div className="table-wrap">
        <table>
          <thead>
            <tr>
              <th>Unit</th>
              <th className="right">Rent</th>
              <th className="right">Bed / bath</th>
              <th>Status</th>
              <th>First seen</th>
            </tr>
          </thead>
          <tbody>
            {w.units.map((u) => <UnitRow key={u.id} u={u} since={w.createdAt} />)}
          </tbody>
        </table>
      </div>
    </article>
  );
}

export default function WatchlistTab({ version }: { version: number }) {
  const [rows, setRows] = useState<WatchedBuilding[] | null>(null);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(() => {
    api.watchlist().then(setRows).catch((e: Error) => setError(e.message));
  }, []);
  useEffect(load, [load, version]);

  if (error) return <p className="notice bad">Couldn't load the watchlist: {error}</p>;
  if (!rows) return <div className="skeleton" style={{ height: 240 }} aria-busy="true" aria-label="Loading watchlist" />;
  if (rows.length === 0)
    return (
      <div className="card empty">
        <strong>No buildings watched yet.</strong>
        Star a listing (☆) in the Listings tab to watch its building. Any unit that lists there later shows up here.
      </div>
    );

  const fresh = rows.reduce((n, w) => n + w.newUnits, 0);
  return (
    <section>
      <div className="metrics">
        <div><span>{rows.length}</span>buildings watched</div>
        <div><span>{rows.reduce((n, w) => n + w.onMarket, 0)}</span>units on the market</div>
        <div><span>{fresh}</span>new since you starred</div>
      </div>
      <div className="watch-list">
        {rows.map((w) => <BuildingCard key={w.id} w={w} onChange={load} />)}
      </div>
    </section>
  );
}
