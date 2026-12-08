import type { Safety } from "../api";

const LABEL = { low: "Low", average: "Average", high: "High", unknown: "Not checked" } as const;
const TONE = { low: "good", average: "", high: "warn", unknown: "" } as const;

/** Nearby violent crime, relative to your other listings; the counts are in the tooltip. */
export default function SafetyBadge({ safety }: { safety?: Safety | null }) {
  if (!safety) return <span className="muted">–</span>;
  const details = safety.notes.join(" · ");
  const unranked = safety.level === "unknown" && safety.notes.length > 0 && !safety.notes[0].startsWith("Nearby crime not");
  return (
    <span className={`badge ${TONE[safety.level]}`} title={details}>
      {unranked ? "Checked" : LABEL[safety.level]}
      {safety.level !== "unknown" && safety.level !== "average" && " crime"}
      {safety.penalty > 0 && <span className="num"> −{safety.penalty}</span>}
      <span className="sr-only"> {details}</span>
    </span>
  );
}
