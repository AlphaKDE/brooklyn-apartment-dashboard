import { useEffect, useState } from "react";
import type { Settings } from "../api";

const BOROUGHS = ["Brooklyn", "Manhattan"];

export default function SettingsPanel({ settings, onSave }: { settings: Settings; onSave: (s: Settings) => void }) {
  const [draft, setDraft] = useState(settings);
  useEffect(() => setDraft(settings), [settings]);

  const num = (key: keyof Settings) => (e: React.ChangeEvent<HTMLInputElement>) =>
    setDraft({ ...draft, [key]: e.target.value === "" ? null : Number(e.target.value) });
  const boroughs = draft.boroughs.split(",").map((b) => b.trim()).filter(Boolean);
  const toggleBorough = (b: string) => {
    const next = boroughs.includes(b) ? boroughs.filter((x) => x !== b) : [...boroughs, b];
    setDraft({ ...draft, boroughs: next.join(",") });
  };

  return (
    <form
      className="settings"
      onSubmit={(e) => {
        e.preventDefault();
        onSave(draft);
      }}
    >
      <h2>Targets</h2>
      <fieldset>
        <legend>Boroughs</legend>
        {BOROUGHS.map((b) => (
          <label key={b} className="inline">
            <input type="checkbox" checked={boroughs.includes(b)} onChange={() => toggleBorough(b)} /> {b}
          </label>
        ))}
      </fieldset>
      <label>
        Ideal share ($/mo)
        <input type="number" step={50} value={draft.idealShare} onChange={num("idealShare")} />
      </label>
      <label>
        Max share with roommate ($/mo)
        <input type="number" step={50} value={draft.maxShare} onChange={num("maxShare")} />
      </label>
      <label>
        Max rent living alone ($/mo)
        <input type="number" step={50} value={draft.maxSoloRent} onChange={num("maxSoloRent")} />
      </label>
      <label>
        Max commute (min)
        <input type="number" value={draft.maxCommuteMin} onChange={num("maxCommuteMin")} />
      </label>
      <label className="inline">
        <input
          type="checkbox"
          checked={draft.requireWasherDryer}
          onChange={(e) => setDraft({ ...draft, requireWasherDryer: e.target.checked })}
        />{" "}
        Require in-unit washer/dryer
      </label>
      <label>
        Annual income (for lotteries, stays on this computer)
        <input type="number" step={1000} value={draft.annualIncome ?? ""} onChange={num("annualIncome")} />
      </label>
      <button type="submit">Save targets</button>
    </form>
  );
}
