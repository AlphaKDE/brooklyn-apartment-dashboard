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
      <p className="small">
        Open Housing Connect lotteries from NYC Open Data. Apply at housingconnect.nyc.gov.{" "}
        <button onClick={() => load(true)}>Refresh</button>
      </p>
      {error && <p className="error">Couldn't load lotteries: {error}</p>}
      {data?.amiPercent != null && data.yourBand ? (
        <p>
          Your income is <strong>{Math.round(data.amiPercent)}% of AMI</strong>, which is the{" "}
          <strong>{BAND_LABEL[data.yourBand] ?? data.yourBand}</strong> income band.{" "}
          <label className="inline">
            <input type="checkbox" checked={onlyEligible} onChange={(e) => setOnlyEligible(e.target.checked)} /> Only
            lotteries with units in your band
          </label>
        </p>
      ) : (
        <p className="warn">Enter your income in the sidebar to check eligibility.</p>
      )}
      <table>
        <thead>
          <tr>
            <th>Deadline</th><th>Lottery</th><th>Borough</th><th>ZIP</th><th>Units</th><th>Studios</th>
            <th>1BR</th><th>In your band</th><th></th>
          </tr>
        </thead>
        <tbody>
          {rows.map((l) => (
            <tr key={l.lotteryId}>
              <td>{l.deadline}</td>
              <td>{l.name}</td>
              <td>{l.borough}</td>
              <td>{l.postcode}</td>
              <td>{l.units}</td>
              <td>{l.studios}</td>
              <td>{l.oneBeds}</td>
              <td>{l.unitsInYourBand ?? "-"}</td>
              <td><a href={l.url} target="_blank" rel="noreferrer">apply</a></td>
            </tr>
          ))}
        </tbody>
      </table>
      {data && rows.length === 0 && <p>No open lotteries match right now.</p>}
    </section>
  );
}
