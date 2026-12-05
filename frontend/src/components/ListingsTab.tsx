import { useCallback, useEffect, useMemo, useState } from "react";
import { api, money, STATUSES, type ListingView } from "../api";
import ListingsMap from "./ListingsMap";

const yn = (b: boolean | null) => (b == null ? "?" : b ? "yes" : "no");

export default function ListingsTab({ version }: { version: number }) {
  const [rows, setRows] = useState<ListingView[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [showFailing, setShowFailing] = useState(false);
  const [statuses, setStatuses] = useState<string[]>(["new", "contacted", "touring", "applied"]);

  const load = useCallback(() => {
    api.listings().then(setRows).catch((e: Error) => setError(e.message));
  }, []);
  useEffect(load, [load, version]);

  const view = useMemo(
    () => (rows ?? []).filter((r) => (showFailing || r.passes) && statuses.includes(r.listing.status)),
    [rows, showFailing, statuses],
  );

  const update = async (id: number, body: Parameters<typeof api.updateListing>[1]) => {
    await api.updateListing(id, body);
    load();
  };

  if (error) return <p className="error">{error}</p>;
  if (!rows) return <p>Loading…</p>;
  if (rows.length === 0) return <p>No listings yet. Import alert emails or add one in Data sources.</p>;

  return (
    <section>
      <div className="metrics">
        <div><span>{rows.filter((r) => r.passes).length}</span>passing filters</div>
        <div><span>{view.length ? Math.round(view[0].score) : "-"}</span>top score</div>
        <div><span>{rows.filter((r) => r.listing.stabilized).length}</span>in stabilized buildings</div>
      </div>
      <div className="filters">
        <label className="inline">
          <input type="checkbox" checked={showFailing} onChange={(e) => setShowFailing(e.target.checked)} /> Show
          listings that fail a hard filter
        </label>
        {STATUSES.map((s) => (
          <label key={s} className="inline">
            <input
              type="checkbox"
              checked={statuses.includes(s)}
              onChange={() => setStatuses(statuses.includes(s) ? statuses.filter((x) => x !== s) : [...statuses, s])}
            />{" "}
            {s}
          </label>
        ))}
      </div>
      <table>
        <thead>
          <tr>
            <th>Score</th><th>Address</th><th>Area</th><th>Rent</th><th>Beds</th><th>Your share</th>
            <th>Commute</th><th>W/D</th><th>Gym</th><th>Stab.</th><th>Status</th><th>Check</th><th>Notes</th>
          </tr>
        </thead>
        <tbody>
          {view.map(({ listing: l, ...r }) => (
            <tr key={l.id} className={r.passes ? "" : "failing"}>
              <td className="score">{r.score}</td>
              <td>{l.url ? <a href={l.url} target="_blank" rel="noreferrer">{l.address}</a> : l.address}</td>
              <td>{l.neighborhood ?? l.borough ?? "-"}</td>
              <td>{money(l.price)}</td>
              <td>{l.beds === 0 ? "studio" : l.beds ?? "?"}</td>
              <td>{money(r.share)}</td>
              <td title={l.commuteVia ?? ""}>{l.commuteMin != null ? `${Math.round(l.commuteMin)} min (${r.tier})` : "?"}</td>
              <td>
                <select
                  aria-label={`washer/dryer for ${l.address}`}
                  value={l.wdConfirmed ? (l.washerDryer ? "yes" : "no") : "unknown"}
                  onChange={(e) => update(l.id, { washerDryer: e.target.value })}
                >
                  <option value="unknown">{l.washerDryer ? "listed" : "?"}</option>
                  <option value="yes">yes</option>
                  <option value="no">no</option>
                </select>
              </td>
              <td>{yn(l.gym)}</td>
              <td>{l.stabilized ? "yes" : ""}</td>
              <td>
                <select
                  aria-label={`status for ${l.address}`}
                  value={l.status}
                  onChange={(e) => update(l.id, { status: e.target.value })}
                >
                  {STATUSES.map((s) => <option key={s}>{s}</option>)}
                </select>
              </td>
              <td className="small">{[...r.reasons, ...r.flags].join("; ")}</td>
              <td>
                <input
                  aria-label={`notes for ${l.address}`}
                  defaultValue={l.notes}
                  onBlur={(e) => e.target.value !== l.notes && update(l.id, { notes: e.target.value })}
                />
              </td>
            </tr>
          ))}
        </tbody>
      </table>
      <ListingsMap rows={view} />
    </section>
  );
}
