import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it } from "vitest";
import WatchlistTab from "../components/WatchlistTab";
import type { WatchedBuilding } from "../api";
import { mockFetch } from "./fetchMock";

const BUILDING: WatchedBuilding = {
  id: 7, address: "1000 Bergen Street", neighborhood: "Crown Heights", borough: "Brooklyn", notes: "",
  createdAt: "2026-12-06T12:00:00Z", stabilized: true,
  building: { level: "ok", penalty: 0, notes: ["24 apartments"], hpdUrl: "https://hpdonline.nyc.gov/x" },
  onMarket: 1, newUnits: 1,
  units: [
    { id: 2, address: "1000 Bergen St #2A", price: 4100, beds: 2, baths: 2, url: null, offMarket: false,
      firstSeen: "2027-03-20T12:00:00Z", status: "new" },
    { id: 1, address: "1000 Bergen Street #4B", price: 3900, beds: 1, baths: 1, url: null, offMarket: true,
      firstSeen: "2026-12-01T12:00:00Z", status: "new" },
  ],
};

describe("WatchlistTab", () => {
  it("explains how to star when empty", async () => {
    mockFetch({ "GET /api/watchlist": [] });
    render(<WatchlistTab version={0} />);
    expect(await screen.findByText("No buildings watched yet.")).toBeInTheDocument();
  });

  it("shows each building's units and marks the ones new since starring", async () => {
    mockFetch({ "GET /api/watchlist": [BUILDING] });
    render(<WatchlistTab version={0} />);
    const card = await screen.findByRole("article", { name: "1000 Bergen Street" });
    expect(within(card).getByText("1 new since starred")).toBeInTheDocument();
    expect(within(card).getByText("Stabilized")).toBeInTheDocument();
    const fresh = within(card).getByText("1000 Bergen St #2A").closest("tr")!;
    expect(within(fresh).getByText("New since starred")).toBeInTheDocument();
    const old = within(card).getByText("1000 Bergen Street #4B").closest("tr")!;
    expect(within(old).getByText("Off market")).toBeInTheDocument();
  });

  it("saves notes and can stop watching", async () => {
    const calls = mockFetch({ "GET /api/watchlist": [BUILDING], "PATCH /api/watchlist/7": {}, "DELETE /api/watchlist/7": new Response(null, { status: 204 }) });
    render(<WatchlistTab version={0} />);
    await userEvent.type(await screen.findByLabelText("notes for 1000 Bergen Street"), "great light");
    await userEvent.tab();
    expect(calls).toContainEqual({ method: "PATCH", path: "/api/watchlist/7", body: { notes: "great light" } });
    await userEvent.click(screen.getByRole("button", { name: "Stop watching 1000 Bergen Street" }));
    expect(calls.some((c) => c.method === "DELETE" && c.path === "/api/watchlist/7")).toBe(true);
  });
});
