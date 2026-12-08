import { useEffect, useState } from "react";
import type { Settings } from "../api";

const BOROUGHS = ["Brooklyn", "Manhattan"];

export default function SettingsPanel({ settings, onSave }: { settings: Settings; onSave: (s: Settings) => Promise<void> | void }) {
  const [draft, setDraft] = useState(settings);
  const [saving, setSaving] = useState(false);
  const [saved, setSaved] = useState(false);
  useEffect(() => setDraft(settings), [settings]);

  const dirty = JSON.stringify(draft) !== JSON.stringify(settings);
  const edit = (next: Settings) => {
    setDraft(next);
    setSaved(false);
  };
  const num = (key: keyof Settings) => (e: React.ChangeEvent<HTMLInputElement>) =>
    edit({ ...draft, [key]: e.target.value === "" ? null : Number(e.target.value) });
  const boroughs = draft.boroughs.split(",").map((b) => b.trim()).filter(Boolean);
  const toggleBorough = (b: string) => {
    const next = boroughs.includes(b) ? boroughs.filter((x) => x !== b) : [...boroughs, b];
    edit({ ...draft, boroughs: next.join(",") });
  };

  return (
    <form
      className="settings"
      onSubmit={async (e) => {
        e.preventDefault();
        setSaving(true);
        try {
          await onSave(draft);
          setSaved(true);
        } finally {
          setSaving(false);
        }
      }}
    >
      <section>
        <h2>Where</h2>
        <fieldset>
          <legend className="sr-only">Boroughs</legend>
          <div className="chips">
            {BOROUGHS.map((b) => (
              <label key={b} className="chip">
                <input type="checkbox" checked={boroughs.includes(b)} onChange={() => toggleBorough(b)} /> {b}
              </label>
            ))}
          </div>
        </fieldset>
        <label>
          Max commute (min)
          <input type="number" min={10} max={90} value={draft.maxCommuteMin} onChange={num("maxCommuteMin")} />
        </label>
      </section>

      <section>
        <h2>Budget per month</h2>
        <label className="money-input">
          Ideal share
          <input type="number" step={50} value={draft.idealShare} onChange={num("idealShare")} />
        </label>
        <label className="money-input">
          Max share with roommate
          <input type="number" step={50} value={draft.maxShare} onChange={num("maxShare")} />
        </label>
        <label className="money-input">
          Max rent living alone
          <input type="number" step={50} value={draft.maxSoloRent} onChange={num("maxSoloRent")} />
        </label>
      </section>

      <section>
        <h2>Must-haves</h2>
        <label className="inline">
          <input
            type="checkbox"
            checked={draft.requireWasherDryer}
            onChange={(e) => edit({ ...draft, requireWasherDryer: e.target.checked })}
          />
          Require in-unit washer/dryer
        </label>
      </section>

      <section>
        <h2>Safety</h2>
        <label>
          Nearby-crime penalty: {draft.crimeWeight ?? 5} pts max
          <input
            type="range"
            min={0}
            max={10}
            value={draft.crimeWeight ?? 5}
            onChange={(e) => edit({ ...draft, crimeWeight: Number(e.target.value) })}
          />
        </label>
        <p className="small" style={{ margin: 0 }}>
          Points off for violent crime within a 5-minute walk, compared with your other listings. 0 turns it off.
        </p>
      </section>

      <section>
        <h2>Lotteries</h2>
        <label className="money-input">
          Annual income
          <input type="number" step={1000} value={draft.annualIncome ?? ""} onChange={num("annualIncome")} />
        </label>
        <p className="small" style={{ margin: 0 }}>Used only to check lottery eligibility. Stays on this computer.</p>
      </section>

      <div className="actions">
        <button type="submit" disabled={saving}>Save targets</button>
        <span className="saved" role="status">{saved && !dirty ? "Saved" : ""}</span>
      </div>
    </form>
  );
}
