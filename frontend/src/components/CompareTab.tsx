import { useEffect, useMemo, useState } from "react";
import { api, money, type ListingView, type Settings } from "../api";

const TOP = 5;

const median = (xs: number[]) => {
  if (!xs.length) return null;
  const s = [...xs].sort((a, b) => a - b);
  const m = Math.floor(s.length / 2);
  return s.length % 2 ? s[m] : (s[m - 1] + s[m]) / 2;
};

/** A listing that fails only because the rent is over the cap. */
const overBudgetOnly = (r: ListingView) => r.reasons.length === 1 && r.reasons[0].startsWith("share $");

interface Side {
  all: ListingView[];
  passing: ListingView[];
  top: ListingView[];
  bestScore: number | null;
  medianShare: number | null;
}

function side(rows: ListingView[]): Side {
  const passing = rows.filter((r) => r.passes).sort((a, b) => b.score - a.score);
  return {
    all: rows,
    passing,
    top: passing.slice(0, TOP),
    bestScore: passing.length ? passing[0].score : null,
    medianShare: median(passing.map((r) => r.share ?? 0).filter(Boolean)),
  };
}

function Column({ title, caption, s, empty }: { title: string; caption: string; s: Side; empty: string }) {
  return (
    <div className="card compare-col">
      <header>
        <h3>{title}</h3>
        <p className="small">{caption}</p>
      </header>
      <div className="compare-stats">
        <div><span className="num">{s.passing.length}</span>passing</div>
        <div><span className="num">{s.bestScore != null ? s.bestScore.toFixed(1) : "-"}</span>best score</div>
        <div><span className="num">{money(s.medianShare)}</span>median you pay</div>
      </div>
      {s.top.length ? (
        <ol className="compare-list">
          {s.top.map((r) => (
            <li key={r.listing.id}>
              <span className="score-sm num">{r.score.toFixed(1)}</span>
              <span className="compare-addr">
                {r.listing.url ? (
                  <a href={r.listing.url} target="_blank" rel="noreferrer">{r.listing.address}</a>
                ) : (
                  r.listing.address
                )}
                <span className="small">
                  {r.listing.neighborhood ?? r.listing.borough ?? ""}
                  {r.listing.commuteMin != null && ` · ${Math.round(r.listing.commuteMin)} min`}
                </span>
              </span>
              <span className="num right">{money(r.share)}</span>
            </li>
          ))}
        </ol>
      ) : (
        <div className="empty">{empty}</div>
      )}
    </div>
  );
}

export default function CompareTab({ version, settings }: { version: number; settings: Settings }) {
  const [rows, setRows] = useState<ListingView[] | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    api.listings().then(setRows).catch((e: Error) => setError(e.message));
  }, [version]);

  const { solo, shared, stretch } = useMemo(() => {
    const active = (rows ?? []).filter((r) => !r.listing.offMarket && r.listing.beds != null);
    const soloRows = active.filter((r) => r.listing.beds! < 2);
    // How many more solo places a bigger budget would let in, if nothing else rules them out.
    const stretch = [200, 400, 600].map((extra) => ({
      extra,
      count: soloRows.filter((r) => overBudgetOnly(r) && (r.share ?? Infinity) <= settings.maxSoloRent + extra).length,
    }));
    return { solo: side(soloRows), shared: side(active.filter((r) => r.listing.beds! >= 2)), stretch };
  }, [rows, settings.maxSoloRent]);

  if (error) return <p className="notice bad">Couldn't load listings: {error}</p>;
  if (!rows) return <div className="skeleton" style={{ height: 320 }} aria-busy="true" aria-label="Loading" />;

  const yearly = solo.medianShare != null && shared.medianShare != null ? (solo.medianShare - shared.medianShare) * 12 : null;
  const budgetGap = (settings.maxSoloRent - settings.maxShare) * 12;

  return (
    <section>
      <div className="notice info">
        {yearly != null ? (
          <>
            Living alone costs about <strong className="num">{money(Math.abs(yearly))}/yr</strong>{" "}
            {yearly >= 0 ? "more" : "less"} than sharing, comparing the median rent you'd pay for listings that pass your
            filters.
          </>
        ) : (
          <>
            At your current maximums, living alone can cost up to <strong className="num">{money(budgetGap)}/yr</strong>{" "}
            more than sharing ({money(settings.maxSoloRent)} vs {money(settings.maxShare)} a month). Real numbers appear
            once both kinds of listings pass your filters.
          </>
        )}
      </div>

      <div className="compare">
        <Column
          title="Living alone"
          caption={`Studios and 1BRs up to ${money(settings.maxSoloRent)}/mo`}
          s={solo}
          empty={
            solo.all.length
              ? "None pass your filters yet. See the stretch budget below."
              : "No studio or 1BR listings yet. Your new 1BR alerts will fill this in."
          }
        />
        <Column
          title="With a roommate"
          caption={`2BR+ with your share up to ${money(settings.maxShare)}/mo`}
          s={shared}
          empty="No 2BR+ listings pass your filters yet."
        />
      </div>

      <div className="card card-pad" style={{ marginTop: 16 }}>
        <h3>Stretching the solo budget</h3>
        <p className="small">
          Studios and 1BRs that fail only because they're over your {money(settings.maxSoloRent)} limit.
        </p>
        <div className="badges">
          {stretch.map((s) => (
            <span key={s.extra} className={`badge ${s.count ? "info" : ""}`}>
              +{money(s.extra)}/mo → {s.count} more
            </span>
          ))}
        </div>
      </div>
    </section>
  );
}
