import { useCallback, useEffect, useMemo, useState } from "react";
import { api, money, STATUSES, type ListingView } from "../api";
import SafetyBadge from "./SafetyBadge";
import ListingsMap from "./ListingsMap";

type SortKey = "score" | "price" | "share" | "commute";
const SORT_VALUE: Record<SortKey, (r: ListingView) => number | null> = {
  score: (r) => r.score,
  price: (r) => r.listing.price,
  share: (r) => r.share,
  commute: (r) => r.listing.commuteMin,
};
const DEFAULT_DIR: Record<SortKey, "asc" | "desc"> = { score: "desc", price: "asc", share: "asc", commute: "asc" };

const scoreBand = (s: number) => (s >= 50 ? "high" : s >= 35 ? "mid" : "low");

function Amenities({ r }: { r: ListingView }) {
  const l = r.listing;
  const items: [string, string][] = [];
  if (l.gym) items.push(["Gym", "info"]);
  if (l.doorman) items.push(["Doorman", "info"]);
  if (l.noFee) items.push(["No fee", "good"]);
  if (l.concession) items.push(["Free months", "good"]);
  if (l.stabilized) items.push(["Stabilized", "good"]);
  if (!items.length) return <span className="muted">–</span>;
  return (
    <div className="badges">
      {items.map(([t, tone]) => (
        <span key={t} className={`badge ${tone}`}>{t}</span>
      ))}
    </div>
  );
}

const BUILDING_LABEL = { ok: "Clean record", watch: "Some issues", bad: "Poor record", unknown: "Not checked" } as const;
const BUILDING_TONE = { ok: "good", watch: "warn", bad: "bad", unknown: "" } as const;

function BuildingCell({ r }: { r: ListingView }) {
  const b = r.building;
  if (!b) return <span className="muted">–</span>;
  const details = b.notes.join(" · ");
  const label = b.level === "ok" && !b.hpdUrl ? "No HPD record" : BUILDING_LABEL[b.level];
  return (
    <div className="building" title={details}>
      <span className={`badge ${BUILDING_TONE[b.level]}`}>
        {label}
        {b.penalty > 0 && <span className="num"> −{b.penalty}</span>}
      </span>
      <span className="sr-only">{details}</span>
      {b.hpdUrl && (
        <a className="small" href={b.hpdUrl} target="_blank" rel="noreferrer" aria-label={`HPD record for ${r.listing.address}`}>
          HPD record ↗
        </a>
      )}
    </div>
  );
}

export default function ListingsTab({ version }: { version: number }) {
  const [rows, setRows] = useState<ListingView[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [showFailing, setShowFailing] = useState(false);
  const [watchedOnly, setWatchedOnly] = useState(false);
  const [statuses, setStatuses] = useState<string[]>(["new", "contacted", "touring", "applied"]);
  const [sort, setSort] = useState<{ key: SortKey; dir: "asc" | "desc" }>({ key: "score", dir: "desc" });

  const load = useCallback(() => {
    api.listings().then(setRows).catch((e: Error) => setError(e.message));
  }, []);
  useEffect(load, [load, version]);

  const view = useMemo(() => {
    const get = SORT_VALUE[sort.key];
    const sign = sort.dir === "asc" ? 1 : -1;
    return (rows ?? [])
      .filter((r) => (showFailing || r.passes) && statuses.includes(r.listing.status))
      .filter((r) => !watchedOnly || r.watchId != null)
      .sort((a, b) => {
        const x = get(a), y = get(b);
        if (x == null) return 1; // unknowns last either way
        if (y == null) return -1;
        return (x - y) * sign;
      });
  }, [rows, showFailing, watchedOnly, statuses, sort]);

  const update = async (id: number, body: Parameters<typeof api.updateListing>[1]) => {
    await api.updateListing(id, body);
    load();
  };

  // Starring watches the whole building, so every unit in it lights up together.
  const toggleWatch = async (r: ListingView) => {
    try {
      if (r.watchId != null) await api.unwatch(r.watchId);
      else await api.watch(r.listing.id);
      load();
    } catch (e) {
      setError((e as Error).message);
    }
  };

  const sortHeader = (key: SortKey, label: string, right = true) => {
    const active = sort.key === key;
    return (
      <th className={right ? "right" : ""} aria-sort={active ? (sort.dir === "asc" ? "ascending" : "descending") : "none"}>
        <button
          className="sort"
          onClick={() => setSort(active ? { key, dir: sort.dir === "asc" ? "desc" : "asc" } : { key, dir: DEFAULT_DIR[key] })}
        >
          {label}
          <span aria-hidden="true">{active ? (sort.dir === "asc" ? "▲" : "▼") : "↕"}</span>
        </button>
      </th>
    );
  };

  if (error) return <p className="notice bad">Couldn't load listings: {error}</p>;
  if (!rows)
    return (
      <div aria-busy="true" aria-label="Loading listings">
        <div className="metrics">
          {[0, 1, 2, 3].map((i) => <div key={i} className="skeleton" style={{ height: 72 }} />)}
        </div>
        <div className="skeleton" style={{ height: 320 }} />
      </div>
    );
  if (rows.length === 0)
    return (
      <div className="card empty">
        <strong>No listings yet.</strong>
        Import alert emails or add one in Data sources.
      </div>
    );

  const passing = rows.filter((r) => r.passes);
  const toVerify = passing.filter((r) => r.flags.length > 0).length;

  return (
    <section>
      <div className="metrics">
        <div><span>{passing.length}</span>passing filters</div>
        <div><span>{passing.length ? Math.round(Math.max(...passing.map((r) => r.score))) : "-"}</span>top score</div>
        <div><span>{toVerify}</span>need a detail confirmed</div>
        <div><span>{rows.filter((r) => r.listing.stabilized).length}</span>in stabilized buildings</div>
      </div>

      <div className="toolbar" role="group" aria-label="Filters">
        <label className="chip">
          <input type="checkbox" checked={showFailing} onChange={(e) => setShowFailing(e.target.checked)} />
          Show listings that fail a hard filter
        </label>
        <label className="chip">
          <input type="checkbox" checked={watchedOnly} onChange={(e) => setWatchedOnly(e.target.checked)} />
          ★ Watched buildings only
        </label>
        <span className="divider" aria-hidden="true" />
        {STATUSES.map((s) => (
          <label key={s} className="chip">
            <input
              type="checkbox"
              checked={statuses.includes(s)}
              onChange={() => setStatuses(statuses.includes(s) ? statuses.filter((x) => x !== s) : [...statuses, s])}
            />
            {s}
          </label>
        ))}
        <span className="count" aria-live="polite">{view.length} shown</span>
      </div>

      <div className="table-wrap">
        <table>
          <thead>
            <tr>
              <th><span className="sr-only">Watch building</span></th>
              {sortHeader("score", "Score", false)}
              <th>Address</th>
              {sortHeader("price", "Rent")}
              <th className="right">Bed / bath</th>
              {sortHeader("share", "Your share")}
              {sortHeader("commute", "Commute")}
              <th>W/D</th>
              <th>Amenities</th>
              <th>Building</th>
              <th>Nearby crime</th>
              <th>Status</th>
              <th>Check</th>
              <th>Notes</th>
            </tr>
          </thead>
          <tbody>
            {view.map((r) => {
              const l = r.listing;
              return (
                <tr key={l.id} className={r.passes ? "" : "failing"}>
                  <td>
                    <button
                      className={`star${r.watchId != null ? " on" : ""}`}
                      aria-pressed={r.watchId != null}
                      aria-label={`Watch the building at ${l.address}`}
                      title={r.watchId != null ? "Watching this building. Click to stop." : "Watch this building"}
                      onClick={() => toggleWatch(r)}
                    >
                      {r.watchId != null ? "★" : "☆"}
                    </button>
                  </td>
                  <td><span className={`score ${scoreBand(r.score)}`}>{r.score.toFixed(1)}</span></td>
                  <td className="addr">
                    {l.url ? <a href={l.url} target="_blank" rel="noreferrer">{l.address}</a> : l.address}
                    <span className="area">{[l.neighborhood, l.borough].filter(Boolean).join(", ") || "–"}</span>
                    {l.offMarket && <span className="badge bad">Off market</span>}
                  </td>
                  <td className="right num">{money(l.price)}</td>
                  <td className="right num">
                    {l.beds === 0 ? "studio" : l.beds ?? "?"} / {l.baths ?? "?"}
                  </td>
                  <td className="right num">{money(r.share)}</td>
                  <td className="right num" title={l.commuteVia ? `via ${l.commuteVia}` : undefined}>
                    {l.commuteMin != null ? (
                      <>
                        {Math.round(l.commuteMin)} min<span className={`tier tier-${r.tier}`}>{r.tier}</span>
                      </>
                    ) : (
                      "?"
                    )}
                  </td>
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
                  <td><Amenities r={r} /></td>
                  <td><BuildingCell r={r} /></td>
                  <td><SafetyBadge safety={r.safety} /></td>
                  <td>
                    <select
                      className="status"
                      data-status={l.status}
                      aria-label={`status for ${l.address}`}
                      value={l.status}
                      onChange={(e) => update(l.id, { status: e.target.value })}
                    >
                      {STATUSES.map((s) => <option key={s}>{s}</option>)}
                    </select>
                  </td>
                  <td>
                    <div className="checks">
                      {r.reasons.map((t) => <span key={t} className="reason">{t}</span>)}
                      {r.flags.map((t) => (
                        <span key={t} className="badge warn" title={t}>
                          {t.replace(/^confirm /, "Confirm ").replace("washer/dryer", "W/D")}
                        </span>
                      ))}
                    </div>
                  </td>
                  <td>
                    <input
                      key={`${l.id}-${l.notes}`}
                      aria-label={`notes for ${l.address}`}
                      placeholder="Add a note"
                      defaultValue={l.notes}
                      onBlur={(e) => e.target.value !== l.notes && update(l.id, { notes: e.target.value })}
                    />
                  </td>
                </tr>
              );
            })}
          </tbody>
        </table>
        {view.length === 0 && (
          <div className="empty">
            <strong>Nothing matches these filters.</strong>
            Turn on more statuses or show listings that fail a hard filter.
          </div>
        )}
      </div>

      <ListingsMap rows={view} />
    </section>
  );
}
