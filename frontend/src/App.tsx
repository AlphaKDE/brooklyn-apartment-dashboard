import { useEffect, useState } from "react";
import { api, type Settings } from "./api";
import SettingsPanel from "./components/SettingsPanel";
import ListingsTab from "./components/ListingsTab";
import LotteriesTab from "./components/LotteriesTab";
import RoommatesTab from "./components/RoommatesTab";
import DataTab from "./components/DataTab";

const TABS = ["Listings", "Lotteries", "Roommates", "Data sources"] as const;
type Tab = (typeof TABS)[number];

export default function App() {
  const [tab, setTab] = useState<Tab>("Listings");
  const [settings, setSettings] = useState<Settings | null>(null);
  const [version, setVersion] = useState(0); // bump to make tabs reload after settings or imports change
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    api.settings().then(setSettings).catch((e: Error) => setError(e.message));
  }, []);

  const save = async (s: Settings) => {
    setSettings(await api.saveSettings(s));
    setVersion((v) => v + 1);
  };

  return (
    <div className="layout">
      <aside>
        <h1>Apartment search</h1>
        {error && <p className="error">Can't reach the API: {error}</p>}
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
        {tab === "Lotteries" && <LotteriesTab version={version} hasIncome={!!settings?.annualIncome} />}
        {tab === "Roommates" && <RoommatesTab />}
        {tab === "Data sources" && <DataTab onImported={() => setVersion((v) => v + 1)} />}
      </main>
    </div>
  );
}
