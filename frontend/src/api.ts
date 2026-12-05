export interface Listing {
  id: number;
  address: string;
  price: number | null;
  beds: number | null;
  url: string | null;
  source: string | null;
  borough: string | null;
  neighborhood: string | null;
  lat: number | null;
  lon: number | null;
  commuteMin: number | null;
  commuteVia: string | null;
  washerDryer: boolean | null;
  wdConfirmed: boolean;
  gym: boolean | null;
  doorman: boolean | null;
  noFee: boolean | null;
  concession: boolean | null;
  stabilized: boolean;
  status: string;
  notes: string;
}

export interface ListingView {
  listing: Listing;
  score: number;
  passes: boolean;
  share: number | null;
  tier: string;
  reasons: string[];
  flags: string[];
}

export interface Settings {
  idealShare: number;
  maxShare: number;
  maxSoloRent: number;
  maxCommuteMin: number;
  fullCommutePointsMin: number;
  boroughs: string;
  requireWasherDryer: boolean;
  annualIncome: number | null;
  householdSize: number;
}

export interface Lottery {
  lotteryId: string;
  name: string;
  borough: string;
  postcode: string;
  deadline: string;
  units: number;
  studios: number;
  oneBeds: number;
  unitsInYourBand: number | null;
  eligible: boolean | null;
  url: string;
}

export interface LotteryResponse {
  amiPercent: number | null;
  yourBand: string | null;
  lotteries: Lottery[];
}

export interface Roommate {
  id?: number;
  name: string;
  contact?: string;
  budget?: number | null;
  moveDate?: string;
  status: string;
  notes?: string;
}

export interface ImportResult {
  found: number;
  added: number;
  updated: number;
}

export interface ImportStatus {
  gmailConfigured: boolean;
  stabilizedBuildings: Record<string, number>;
}

export const STATUSES = ["new", "contacted", "touring", "applied", "passed"] as const;
export const ROOMMATE_STATUSES = ["lead", "chatted", "met", "confirmed", "passed"] as const;

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const res = await fetch(path, init);
  if (!res.ok) {
    let msg = `${res.status} ${res.statusText}`;
    try {
      const body = await res.json();
      if (body?.error) msg = body.error;
    } catch {
      /* not JSON */
    }
    throw new Error(msg);
  }
  return res.status === 204 ? (undefined as T) : res.json();
}

const json = (method: string, body: unknown): RequestInit => ({
  method,
  headers: { "Content-Type": "application/json" },
  body: JSON.stringify(body),
});

export const api = {
  settings: () => request<Settings>("/api/settings"),
  saveSettings: (s: Settings) => request<Settings>("/api/settings", json("PUT", s)),
  listings: () => request<ListingView[]>("/api/listings"),
  addListing: (b: { address: string; url: string; price: number; beds: number; description: string }) =>
    request<{ added: number; updated: number }>("/api/listings", json("POST", b)),
  updateListing: (id: number, b: { status?: string; notes?: string; washerDryer?: string; gym?: boolean }) =>
    request<Listing>(`/api/listings/${id}`, json("PATCH", b)),
  lotteries: (refresh = false) => request<LotteryResponse>(`/api/lotteries?refresh=${refresh}`),
  roommates: () => request<Roommate[]>("/api/roommates"),
  addRoommate: (r: Roommate) => request<Roommate>("/api/roommates", json("POST", r)),
  updateRoommate: (r: Roommate) => request<Roommate>(`/api/roommates/${r.id}`, json("PUT", r)),
  deleteRoommate: (id: number) => request<void>(`/api/roommates/${id}`, { method: "DELETE" }),
  importStatus: () => request<ImportStatus>("/api/import/status"),
  importGmail: (since: string) => request<ImportResult>(`/api/import/gmail?since=${since}`, { method: "POST" }),
  importEml: (files: File[]) => {
    const form = new FormData();
    files.forEach((f) => form.append("files", f));
    return request<ImportResult>("/api/import/eml", { method: "POST", body: form });
  },
  loadStabilized: (borough: string) =>
    request<{ buildings: number; matchingListings: number }>(`/api/import/stabilized/${borough}`, { method: "POST" }),
};

export const money = (n: number | null | undefined) =>
  n == null ? "-" : `$${Math.round(n).toLocaleString("en-US")}`;
