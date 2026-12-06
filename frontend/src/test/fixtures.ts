import type { Listing, ListingView } from "../api";

export function listing(over: Partial<Listing> = {}): Listing {
  return {
    id: 1, address: "1000 Bergen Street #4B", price: 5200, beds: 2, url: "https://streeteasy.com/x", source: "streeteasy",
    borough: "Brooklyn", neighborhood: "Crown Heights", lat: 40.67, lon: -73.95, commuteMin: 27.4,
    commuteVia: "Franklin Av (C)", washerDryer: true, wdConfirmed: false, gym: true, doorman: null, noFee: true,
    concession: null, stabilized: false, status: "new", notes: "", ...over,
  };
}

export function view(over: Partial<ListingView> = {}, l: Partial<Listing> = {}): ListingView {
  return {
    listing: listing(l), score: 80, passes: true, share: 2600, tier: "A", reasons: [], flags: [],
    building: { level: "ok", penalty: 0, notes: ["24 apartments"], hpdUrl: "https://hpdonline.nyc.gov/hpdonline/building/1" },
    ...over,
  };
}
