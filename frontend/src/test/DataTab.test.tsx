import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import DataTab from "../components/DataTab";
import { mockFetch } from "./fetchMock";

const STATUS = { gmailConfigured: false, stabilizedBuildings: { Brooklyn: 0, Manhattan: 0 } };

describe("DataTab", () => {
  it("adds a listing by hand", async () => {
    const calls = mockFetch({ "GET /api/import/status": STATUS, "POST /api/listings": { added: 1, updated: 0 } });
    const onImported = vi.fn();
    render(<DataTab onImported={onImported} />);
    await userEvent.type(screen.getByLabelText(/Address, with unit/), "1000 Bergen St #4B");
    await userEvent.type(screen.getByLabelText(/Total rent/), "5200");
    await userEvent.type(screen.getByLabelText(/Description/), "washer/dryer, gym");
    await userEvent.click(screen.getByRole("button", { name: "Add listing" }));
    expect(await screen.findByRole("status")).toHaveTextContent("Added.");
    expect(calls.find((c) => c.method === "POST")?.body).toMatchObject({
      address: "1000 Bergen St #4B", price: 5200, beds: 2, description: "washer/dryer, gym",
    });
    expect(onImported).toHaveBeenCalled();
  });

  it("disables Gmail import until it is configured", async () => {
    mockFetch({ "GET /api/import/status": STATUS });
    render(<DataTab onImported={() => {}} />);
    expect(await screen.findByText(/Set GMAIL_USER/)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /Pull StreetEasy/ })).toBeDisabled();
  });

  it("loads a stabilized list and reports matches", async () => {
    mockFetch({
      "GET /api/import/status": STATUS,
      "POST /api/import/stabilized/Brooklyn": { buildings: 12345, matchingListings: 2 },
    });
    render(<DataTab onImported={() => {}} />);
    const buttons = await screen.findAllByRole("button", { name: "Download and load" });
    await userEvent.click(buttons[0]);
    expect(await screen.findByRole("status")).toHaveTextContent("12,345 Brooklyn buildings loaded. 2 of your listings match.");
  });

  it("shows a pull in progress and the background building checks", async () => {
    mockFetch({
      "GET /api/import/status": {
        ...STATUS,
        gmailConfigured: true,
        autoPull: {
          enabled: true, intervalMinutes: 60, lastRun: "2026-12-06T22:00:00Z", lastOk: true,
          lastMessage: "84 found: 2 new, 82 updated", nextRun: "2026-12-06T23:00:00Z",
          runningSince: "2026-12-06T23:00:05Z", buildingChecksLeft: 3,
        },
      },
    });
    render(<DataTab onImported={() => {}} />);
    expect(await screen.findByText(/Pulling now/)).toBeInTheDocument();
    expect(screen.getByText(/Checking NYC building records for 3 listings/)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /Pull StreetEasy/ })).toBeDisabled();
  });

  it("runs a Zillow search and reports what's left of the plan", async () => {
    const zillowSearch = {
      enabled: true, lastRun: null, lastOk: false, lastMessage: null, nextRun: null, runningSince: null,
      requestsLeft: 93, intervalHours: 24,
    };
    const calls = mockFetch({
      "GET /api/import/status": { ...STATUS, zillowSearch },
      "POST /api/import/zillow": { searches: 2, found: 40, added: 12, updated: 3, requestsLeft: 91 },
    });
    const onImported = vi.fn();
    render(<DataTab onImported={onImported} />);
    expect(await screen.findByText("93")).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Search Zillow now" }));
    expect(await screen.findByRole("status")).toHaveTextContent("40 listings found: 12 new, 3 updated (91 requests left");
    expect(calls.some((c) => c.method === "POST" && c.path === "/api/import/zillow")).toBe(true);
    expect(onImported).toHaveBeenCalled();
  });

  it("explains how to turn the Zillow search on", async () => {
    mockFetch({ "GET /api/import/status": STATUS });
    render(<DataTab onImported={() => {}} />);
    expect(await screen.findByText("aptdash.zillow.rapidapi-key")).toBeInTheDocument();
  });
});
