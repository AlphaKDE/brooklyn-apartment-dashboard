import { useEffect, useState } from "react";
import { api, type ImportStatus } from "../api";

export default function DataTab({ onImported }: { onImported: () => void }) {
  const [status, setStatus] = useState<ImportStatus | null>(null);
  const [since, setSince] = useState("2026-12-01");
  const [message, setMessage] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [form, setForm] = useState({ address: "", url: "", price: "", beds: "2", description: "" });

  const refreshStatus = () => api.importStatus().then(setStatus).catch(() => setStatus(null));
  useEffect(() => {
    refreshStatus();
  }, []);

  const run = async (label: string, p: () => Promise<string>) => {
    setBusy(true);
    setMessage(`${label}…`);
    try {
      setMessage(await p());
      onImported();
      refreshStatus();
    } catch (e) {
      setMessage(`${label} failed: ${(e as Error).message}`);
    } finally {
      setBusy(false);
    }
  };

  return (
    <section className="data">
      {message && <p role="status">{message}</p>}

      <h3>Alert emails</h3>
      <div className="row">
        <label>
          Since <input type="date" value={since} onChange={(e) => setSince(e.target.value)} />
        </label>
        <button
          disabled={busy || !status?.gmailConfigured}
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
      {status && !status.gmailConfigured && (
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
        <label>Listing URL<input value={form.url} onChange={(e) => setForm({ ...form, url: e.target.value })} /></label>
        <div className="row">
          <label>Total rent<input type="number" value={form.price} onChange={(e) => setForm({ ...form, price: e.target.value })} /></label>
          <label>Bedrooms (0 = studio)<input type="number" min={0} value={form.beds} onChange={(e) => setForm({ ...form, beds: e.target.value })} /></label>
        </div>
        <label>Description (amenities are detected automatically)<textarea value={form.description} onChange={(e) => setForm({ ...form, description: e.target.value })} /></label>
        <button type="submit" disabled={busy}>Add listing</button>
      </form>

      <h3>Rent-stabilized building lists</h3>
      {["Brooklyn", "Manhattan"].map((b) => (
        <div key={b} className="row">
          <span>{b}: {status?.stabilizedBuildings?.[b]?.toLocaleString() ?? 0} buildings loaded</span>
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
    </section>
  );
}
