import { useCallback, useEffect, useState } from "react";
import { api, ROOMMATE_STATUSES, type Roommate } from "../api";

const EMPTY: Roommate = { name: "", contact: "", budget: null, moveDate: "", status: "lead", notes: "" };

export default function RoommatesTab() {
  const [rows, setRows] = useState<Roommate[]>([]);
  const [draft, setDraft] = useState<Roommate>(EMPTY);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(() => {
    api.roommates().then(setRows).catch((e: Error) => setError(e.message));
  }, []);
  useEffect(load, [load]);

  const run = (p: Promise<unknown>) => p.then(load).catch((e: Error) => setError(e.message));

  return (
    <section>
      {error && <p className="notice bad">{error}</p>}
      <form
        className="card card-pad row"
        style={{ marginBottom: 16 }}
        onSubmit={(e) => {
          e.preventDefault();
          if (!draft.name.trim()) return;
          run(api.addRoommate(draft)).then(() => setDraft(EMPTY));
        }}
      >
        <input aria-label="name" placeholder="Name" value={draft.name} onChange={(e) => setDraft({ ...draft, name: e.target.value })} />
        <input aria-label="contact" placeholder="Contact" value={draft.contact} onChange={(e) => setDraft({ ...draft, contact: e.target.value })} />
        <input
          aria-label="budget"
          type="number"
          placeholder="Budget"
          value={draft.budget ?? ""}
          onChange={(e) => setDraft({ ...draft, budget: e.target.value ? Number(e.target.value) : null })}
        />
        <input aria-label="move date" type="date" value={draft.moveDate} onChange={(e) => setDraft({ ...draft, moveDate: e.target.value })} />
        <button type="submit">Add roommate</button>
      </form>
      <div className="table-wrap">
      <table>
        <thead>
          <tr><th>Name</th><th>Contact</th><th className="right">Budget</th><th>Move date</th><th>Status</th><th>Notes</th><th></th></tr>
        </thead>
        <tbody>
          {rows.map((r) => (
            <tr key={r.id}>
              <td>{r.name}</td>
              <td>{r.contact}</td>
              <td className="right num">{r.budget ? `$${r.budget.toLocaleString("en-US")}` : ""}</td>
              <td className="num">{r.moveDate}</td>
              <td>
                <select aria-label={`status for ${r.name}`} value={r.status} onChange={(e) => run(api.updateRoommate({ ...r, status: e.target.value }))}>
                  {ROOMMATE_STATUSES.map((s) => <option key={s}>{s}</option>)}
                </select>
              </td>
              <td>
                <input
                  aria-label={`notes for ${r.name}`}
                  defaultValue={r.notes}
                  onBlur={(e) => e.target.value !== r.notes && run(api.updateRoommate({ ...r, notes: e.target.value }))}
                />
              </td>
              <td><button onClick={() => run(api.deleteRoommate(r.id!))}>Remove</button></td>
            </tr>
          ))}
        </tbody>
      </table>
      {rows.length === 0 && <div className="empty"><strong>No roommate candidates yet.</strong>Add someone above to start tracking.</div>}
      </div>
    </section>
  );
}
