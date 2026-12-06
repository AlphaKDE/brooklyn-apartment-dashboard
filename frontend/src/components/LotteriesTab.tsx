import { useCallback, useEffect, useState } from "react";
import { api, type LotteryResponse } from "../api";

const BAND_LABEL: Record<string, string> = {
  ext_low: "extremely low", very_low: "very low", low: "low", moderate: "moderate", middle: "middle", above: "above middle",
};

export default function LotteriesTab({ version, hasIncome }: { version: number; hasIncome: boolean }) {
  const [data, setData] = useState<LotteryResponse | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [onlyEligible, setOnlyEligible] = useState(true);

  const load = useCallback((refresh: boolean) => {
    setError(null);
    api.lotteries(refresh).then(setData).catch((e: Error) => setError(e.message));
  }, []);
  useEffect(() => load(false), [load, version]);

  const rows = (data?.lotteries ?? []).filter((l) => !onlyEligible || !hasIncome || l.eligible);

  return (
    <section>
      <div className="toolbar">
        <span className="small">Open Housing Connect lotteries from NYC Open Data. Apply at housingconnect.nyc.gov.</span>
        <button style={{ marginLeft: "auto" }} onClick={() => load(true)}>Refresh</button>
      </div>
      {error && <p className="notice bad">Couldn't load lotteries: {error}</p>}
      {data?.amiPercent != null && data.yourBand ? (
        <p className="notice info">
          Your income is <strong>{Math.round(data.amiPercent)}% of AMI</strong>, which is the{" "}
          <strong>{BAND_LABEL[data.yourBand] ?? data.yourBand}</strong> income band.{" "}
          <label className="inline">
            <input type="checkbox" checked={onlyEligible} onChange={(e) => setOnlyEligible(e.target.checked)} /> Only
            lotteries with units in your band
          </label>
        </p>
      ) : (
        <p className="notice warn">Enter your income in the sidebar to check eligibility.</p>
      )}
      <div className="table-wrap">
      <table>
        <thead>
          <tr>
            <th>Deadline</th><th>Lottery</th><th>Borough</th><th>ZIP</th><th className="right">Units</th><th className="right">Studios</th>
            <th className="right">1BR</th><th className="right">In your band</th><th></th>
          </tr>
        </thead>
        <tbody>
          {rows.map((l) => (
            <tr key={l.lotteryId}>
              <td className="num">{l.deadline}</td>
              <td>{l.name}</td>
              <td>{l.borough}</td>
              <td>{l.postcode}</td>
              <td className="right num">{l.units}</td>
              <td className="right num">{l.studios}</td>
              <td className="right num">{l.oneBeds}</td>
              <td className="right num">{l.unitsInYourBand ?? "-"}</td>
              <td><a href={l.url} target="_blank" rel="noreferrer">Apply</a></td>
            </tr>
          ))}
        </tbody>
      </table>
      {data && rows.length === 0 && <div className="empty"><strong>No open lotteries match right now.</strong>Try again later; new lotteries open every week.</div>}
      </div>
    </section>
  );
}
