import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import App from "../App";
import { mockFetch } from "./fetchMock";

vi.mock("../components/ListingsMap", () => ({ default: () => null }));

const SETTINGS = {
  idealShare: 2500, maxShare: 2800, maxSoloRent: 3400, maxCommuteMin: 40, fullCommutePointsMin: 20,
  boroughs: "Brooklyn", requireWasherDryer: true, annualIncome: null, householdSize: 1, crimeWeight: 5,
};

describe("App", () => {
  it("saves targets from the sidebar", async () => {
    const calls = mockFetch({ "GET /api/settings": SETTINGS, "PUT /api/settings": (init?: RequestInit) => JSON.parse(String(init?.body)), "GET /api/listings": [] });
    render(<App />);
    const maxShare = await screen.findByLabelText(/Max share with roommate/);
    await userEvent.clear(maxShare);
    await userEvent.type(maxShare, "2900");
    await userEvent.click(screen.getByLabelText("Manhattan"));
    await userEvent.click(screen.getByRole("button", { name: "Save targets" }));
    expect(calls.find((c) => c.method === "PUT")?.body).toMatchObject({ maxShare: 2900, boroughs: "Brooklyn,Manhattan" });
  });

  it("switches tabs", async () => {
    mockFetch({ "GET /api/settings": SETTINGS, "GET /api/listings": [], "GET /api/roommates": [] });
    render(<App />);
    await userEvent.click(screen.getByRole("tab", { name: "Roommates" }));
    expect(await screen.findByRole("button", { name: "Add roommate" })).toBeInTheDocument();
  });
});
