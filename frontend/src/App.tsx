import { useEffect, useRef, useState } from "react";
import { api, type Settings } from "./api";
import SettingsPanel from "./components/SettingsPanel";
import ListingsTab from "./components/ListingsTab";
import LotteriesTab from "./components/LotteriesTab";
import RoommatesTab from "./components/RoommatesTab";
import DataTab from "./components/DataTab";
import CompareTab from "./components/CompareTab";
import WatchlistTab from "./components/WatchlistTab";

const TABS = ["Listings", "Watchlist", "Solo vs roommate", "Lotteries", "Roommates", "Data sources"] as const;
type Tab = (typeof TABS)[number];

export default function App() {
  const [tab, setTab] = useState<Tab>("Listings");
  const [settings, setSettings] = useState<Settings | null>(null);
  const [version, setVersion] = useState(0); // bump to make tabs reload after settings or imports change
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    api.settings().then(setSettings).catch((e: Error) => setError(e.message));
  }, []);

  // Email pulls run on the backend's schedule: reload the tabs when one finishes, and again when the
  // background building checks are done. Check every minute, or every 10 s while something is running.
  const [busy, setBusy] = useState(false);
  const seen = useRef<{ lastRun?: string | null; checks: number } | null>(null);
  useEffect(() => {
    const check = () =>
      api
        .importStatus()
        .then((st) => {
          const a = st.autoPull;
          const now = { lastRun: a?.lastRun, checks: a?.buildingChecksLeft ?? 0 };
          const was = seen.current;
          if (was && (was.lastRun !== now.lastRun || (was.checks > 0 && now.checks === 0))) setVersion((v) => v + 1);
          seen.current = now;
          setBusy(!!a?.runningSince || now.checks > 0);
        })
        .catch(() => {});
    check();
    const t = setInterval(check, busy ? 10_000 : 60_000);
    return () => clearInterval(t);
  }, [busy]);

  const save = async (s: Settings) => {
    setSettings(await api.saveSettings(s));
    setVersion((v) => v + 1);
  };

  return (
    <div className="layout">
      <aside>
        <div className="brand">
          <h1>Apartment search</h1>
          <p>May 2027 move · commute to 200 West St</p>
        </div>
        {error && <p className="notice bad">Can't reach the API: {error}</p>}
        {settings && <SettingsPanel settings={settings} onSave={save} />}
      </aside>
      <main>
        <nav role="tablist">
          {TABS.map((t) => (
            <button key={t} role="tab" aria-selected={tab === t} onClick={() => setTab(t)}>
              {t}
            </button>
          ))}
        </nav>
        {tab === "Listings" && <ListingsTab version={version} />}
        {tab === "Watchlist" && <WatchlistTab version={version} />}
        {tab === "Solo vs roommate" && settings && <CompareTab version={version} settings={settings} />}
        {tab === "Lotteries" && <LotteriesTab version={version} hasIncome={!!settings?.annualIncome} />}
        {tab === "Roommates" && <RoommatesTab />}
        {tab === "Data sources" && <DataTab onImported={() => setVersion((v) => v + 1)} />}
      </main>
    </div>
  );
}
