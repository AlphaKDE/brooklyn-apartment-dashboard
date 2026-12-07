import { useEffect, useState } from "react";
import { api, time, type ImportStatus } from "../api";

type Message = { text: string; tone: "info" | "good" | "bad" };

export default function DataTab({ onImported }: { onImported: () => void }) {
  const [status, setStatus] = useState<ImportStatus | null>(null);
  const [since, setSince] = useState("2026-12-01");
  const [message, setMessage] = useState<Message | null>(null);
  const [busy, setBusy] = useState(false);
  const [form, setForm] = useState({ address: "", url: "", price: "", beds: "2", description: "" });

  const refreshStatus = () => api.importStatus().then(setStatus).catch(() => setStatus(null));
  useEffect(() => {
    refreshStatus();
  }, []);

  // Keep the status line current while a pull or the background building checks run (App reloads the listings).
  const pulling = !!status?.autoPull?.runningSince;
  const checksLeft = status?.autoPull?.buildingChecksLeft ?? 0;
  const zillow = status?.zillowSearch;
  const working = pulling || checksLeft > 0 || !!zillow?.runningSince;
  useEffect(() => {
    if (!working) return;
    const t = setInterval(refreshStatus, 5000);
    return () => clearInterval(t);
  }, [working]);

  const run = async (label: string, p: () => Promise<string>) => {
    setBusy(true);
    setMessage({ text: `${label}…`, tone: "info" });
    try {
      setMessage({ text: await p(), tone: "good" });
      onImported();
      refreshStatus();
    } catch (e) {
      setMessage({ text: `${label} failed: ${(e as Error).message}`, tone: "bad" });
    } finally {
      setBusy(false);
    }
  };

  const gmailOn = !!status?.gmailConfigured;

  return (
    <section className="data">
      {message && <p role="status" className={`notice ${message.tone}`} style={{ margin: 0 }}>{message.text}</p>}

      <div className="card card-pad">
        <h3>Alert emails</h3>
        <p className="small">
          <span className={`dot ${gmailOn ? "on" : "off"}`} aria-hidden="true" />
          {gmailOn ? "Gmail connected (read-only)." : "Gmail not connected."} Reads StreetEasy and Zillow alerts in your inbox.
        </p>
        <div className="row">
          <label style={{ flex: "0 1 180px" }}>
            Since <input type="date" value={since} onChange={(e) => setSince(e.target.value)} />
          </label>
          <button
            className="primary"
            disabled={busy || !gmailOn || pulling}
            onClick={() =>
              run("Reading Gmail", async () => {
                const r = await api.importGmail(since);
                return `${r.found} listings found: ${r.added} new, ${r.updated} updated.`;
              })
            }
          >
            Pull StreetEasy / Zillow alerts from Gmail
          </button>
        </div>
        {status?.autoPull?.enabled && (
          <p className="small">
            Pulls automatically every {status.autoPull.intervalMinutes} min while the backend runs.{" "}
            {pulling && <strong>Pulling now (started {time(status.autoPull.runningSince!)})… </strong>}
            {status.autoPull.lastRun ? (
              <>
                Last run {time(status.autoPull.lastRun)}:{" "}
                <span className={status.autoPull.lastOk ? "" : "error"}>{status.autoPull.lastMessage}</span>. Next{" "}
                {time(status.autoPull.nextRun)}.
              </>
            ) : (
              !pulling && "First run shortly after startup."
            )}
            {checksLeft > 0 && (
              <>
                {" "}Checking NYC building records for {checksLeft} listing{checksLeft === 1 ? "" : "s"} in the background.
              </>
            )}
          </p>
        )}
        {status && !gmailOn && (
          <p className="small">Set GMAIL_USER and GMAIL_APP_PASSWORD before starting the backend to enable this (see README).</p>
        )}
        <label>
          Or upload saved .eml files{" "}
          <input
            type="file"
            accept=".eml,message/rfc822"
            multiple
            onChange={(e) => {
              const files = Array.from(e.target.files ?? []);
              if (files.length)
                run("Importing", async () => {
                  const r = await api.importEml(files);
                  return `${r.found} listings found: ${r.added} new, ${r.updated} updated.`;
                });
            }}
          />
        </label>
      </div>

      <div className="card card-pad">
        <h3>Zillow search</h3>
        {zillow?.enabled ? (
          <>
            <p className="small">
              <span className="dot on" aria-hidden="true" />
              Searches Zillow rentals in your commute area every {zillow.intervalHours} h through RapidAPI, including
              listings Zillow never emails. One request per search
              {zillow.requestsLeft != null && <> · <strong>{zillow.requestsLeft}</strong> requests left this month</>}.
            </p>
            <p className="small">
              {zillow.runningSince ? (
                <strong>Searching now (started {time(zillow.runningSince)})…</strong>
              ) : zillow.lastRun ? (
                <>
                  Last search {time(zillow.lastRun)}:{" "}
                  <span className={zillow.lastOk ? "" : "error"}>{zillow.lastMessage}</span>. Next {time(zillow.nextRun)}.
                </>
              ) : (
                "First search a couple of minutes after startup."
              )}
            </p>
            <button
              disabled={busy || !!zillow.runningSince}
              onClick={() =>
                run("Searching Zillow", async () => {
                  const r = await api.searchZillow();
                  return `Zillow: ${r.found} listings found: ${r.added} new, ${r.updated} updated` +
                    (r.requestsLeft != null ? ` (${r.requestsLeft} requests left this month).` : ".");
                })
              }
            >
              Search Zillow now
            </button>
          </>
        ) : (
          <p className="small">
            <span className="dot off" aria-hidden="true" />
            Off. Put <code>aptdash.zillow.rapidapi-key</code> in <code>backend/config/secrets.properties</code> and restart
            the backend to search Zillow directly.
          </p>
        )}
      </div>

      <div className="card card-pad">
        <h3>Add a listing by hand</h3>
        <form
          onSubmit={(e) => {
            e.preventDefault();
            if (!form.address || !form.price) return;
            run("Adding", async () => {
              await api.addListing({ ...form, price: Number(form.price), beds: Number(form.beds) });
              setForm({ address: "", url: "", price: "", beds: "2", description: "" });
              return "Added.";
            });
          }}
        >
          <label>Address, with unit<input value={form.address} placeholder="123 Bergen St #4B, Brooklyn" onChange={(e) => setForm({ ...form, address: e.target.value })} /></label>
          <label>Listing URL<input value={form.url} placeholder="https://" onChange={(e) => setForm({ ...form, url: e.target.value })} /></label>
          <div className="row">
            <label className="money-input">Total rent<input type="number" value={form.price} onChange={(e) => setForm({ ...form, price: e.target.value })} /></label>
            <label>Bedrooms (0 = studio)<input type="number" min={0} value={form.beds} onChange={(e) => setForm({ ...form, beds: e.target.value })} /></label>
          </div>
          <label>Description (amenities are detected automatically)<textarea value={form.description} onChange={(e) => setForm({ ...form, description: e.target.value })} /></label>
          <button type="submit" disabled={busy}>Add listing</button>
        </form>
      </div>

      <div className="card card-pad">
        <h3>NYC building records</h3>
        <p className="small">
          Open HPD violations, HPD complaints and 311 noise complaints for each listing's building, from NYC Open Data.
          New listings are checked on import; records refresh weekly.
        </p>
        <button
          disabled={busy}
          onClick={() =>
            run("Checking building records (about a minute)", async () => {
              const r = await api.refreshBuildings();
              return `Checked ${r.checked} of ${r.listings} buildings.`;
            })
          }
        >
          Refresh building records
        </button>
      </div>

      <div className="card card-pad">
        <h3>Rent-stabilized building lists</h3>
        <p className="small">From the city's DHCR list. A match means the building has stabilized units, not necessarily this one.</p>
        {["Brooklyn", "Manhattan"].map((b) => (
          <div key={b} className="stab-row">
            <span>
              <strong>{b}</strong>{" "}
              <span className="muted num">{status?.stabilizedBuildings?.[b]?.toLocaleString() ?? 0}</span>{" "}
              <span className="muted">buildings loaded</span>
            </span>
            <button
              disabled={busy}
              onClick={() =>
                run(`Downloading the ${b} list (takes a minute)`, async () => {
                  const r = await api.loadStabilized(b);
                  return `${r.buildings.toLocaleString()} ${b} buildings loaded. ${r.matchingListings} of your listings match.`;
                })
              }
            >
              Download and load
            </button>
          </div>
        ))}
      </div>
    </section>
  );
}
