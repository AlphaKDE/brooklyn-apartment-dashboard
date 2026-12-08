import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import ListingsTab from "../components/ListingsTab";
import { mockFetch } from "./fetchMock";
import { view } from "./fixtures";

vi.mock("../components/ListingsMap", () => ({ default: () => <div data-testid="map" /> }));

const ROWS = [
  view({ score: 91 }, { id: 1, address: "1000 Bergen Street #4B" }),
  view({ score: 40, passes: false, reasons: ["commute 44 min over 40"] }, { id: 2, address: "9 Far Away St" }),
  view({ score: 70 }, { id: 3, address: "55 Hanson Place #2C", stabilized: true }),
];

describe("ListingsTab", () => {
  it("shows passing listings by default with metrics", async () => {
    mockFetch({ "GET /api/listings": ROWS });
    render(<ListingsTab version={0} />);
    expect(await screen.findByText("1000 Bergen Street #4B")).toBeInTheDocument();
    expect(screen.queryByText("9 Far Away St")).not.toBeInTheDocument();
    expect(screen.getByText("passing filters").firstChild).toHaveTextContent("2");
    expect(screen.getByText("in stabilized buildings").firstChild).toHaveTextContent("1");
  });

  it("can reveal failing listings with their reasons", async () => {
    mockFetch({ "GET /api/listings": ROWS });
    render(<ListingsTab version={0} />);
    await screen.findByText("1000 Bergen Street #4B");
    await userEvent.click(screen.getByLabelText(/fail a hard filter/));
    const row = screen.getByText("9 Far Away St").closest("tr")!;
    expect(within(row).getByText("commute 44 min over 40")).toBeInTheDocument();
  });

  it("patches status and reloads", async () => {
    const calls = mockFetch({ "GET /api/listings": ROWS, "PATCH /api/listings/1": {} });
    render(<ListingsTab version={0} />);
    await userEvent.selectOptions(await screen.findByLabelText("status for 1000 Bergen Street #4B"), "touring");
    expect(calls).toContainEqual({ method: "PATCH", path: "/api/listings/1", body: { status: "touring" } });
    expect(calls.filter((c) => c.method === "GET").length).toBeGreaterThan(1);
  });

  it("sorts by a column header, toggling direction", async () => {
    mockFetch({
      "GET /api/listings": [
        view({ score: 91 }, { id: 1, address: "A St", price: 5200 }),
        view({ score: 70 }, { id: 3, address: "B St", price: 3900 }),
      ],
    });
    render(<ListingsTab version={0} />);
    await screen.findByText("A St");
    const addresses = () => Array.from(document.querySelectorAll("td.addr a")).map((a) => a.textContent);
    expect(addresses()).toEqual(["A St", "B St"]); // score, high first
    await userEvent.click(screen.getByRole("button", { name: /Rent/ }));
    expect(addresses()).toEqual(["B St", "A St"]); // rent, cheapest first
    expect(screen.getByRole("columnheader", { name: /Rent/ })).toHaveAttribute("aria-sort", "ascending");
    await userEvent.click(screen.getByRole("button", { name: /Rent/ }));
    expect(addresses()).toEqual(["A St", "B St"]);
  });

  it("shows an empty state", async () => {
    mockFetch({ "GET /api/listings": [] });
    render(<ListingsTab version={0} />);
    expect(await screen.findByText(/No listings yet/)).toBeInTheDocument();
  });
});

describe("ListingsTab building records", () => {
  it("shows the building's record with its point penalty and an HPD link", async () => {
    mockFetch({
      "GET /api/listings": [
        view(
          {
            score: 47,
            building: {
              level: "bad", penalty: 8, hpdUrl: "https://hpdonline.nyc.gov/hpdonline/building/996161",
              notes: ["24 apartments", "28 open violations, 7 hazardous (Class C)"],
            },
          },
          { id: 1, address: "1044 Bedford Avenue #6D" },
        ),
      ],
    });
    render(<ListingsTab version={0} />);
    expect(await screen.findByText("Poor record")).toHaveTextContent("Poor record −8");
    expect(screen.getByText(/7 hazardous \(Class C\)/)).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "HPD record for 1044 Bedford Avenue #6D" })).toHaveAttribute(
      "href", "https://hpdonline.nyc.gov/hpdonline/building/996161",
    );
  });

  it("stars a building and can show only watched buildings", async () => {
    const rows = [
      view({ score: 91 }, { id: 1, address: "1000 Bergen Street #4B" }),
      { ...view({ score: 70 }, { id: 3, address: "55 Hanson Place #2C" }), watchId: 4 },
    ];
    const calls = mockFetch({ "GET /api/listings": rows, "POST /api/watchlist": { id: 5 }, "DELETE /api/watchlist/4": new Response(null, { status: 204 }) });
    render(<ListingsTab version={0} />);
    const star = await screen.findByRole("button", { name: "Watch the building at 1000 Bergen Street #4B" });
    expect(star).toHaveAttribute("aria-pressed", "false");
    await userEvent.click(star);
    expect(calls).toContainEqual({ method: "POST", path: "/api/watchlist", body: { listingId: 1 } });

    await userEvent.click(screen.getByRole("button", { name: "Watch the building at 55 Hanson Place #2C" }));
    expect(calls.some((c) => c.method === "DELETE" && c.path === "/api/watchlist/4")).toBe(true);

    await userEvent.click(screen.getByLabelText(/Watched buildings only/));
    expect(screen.queryByText("1000 Bergen Street #4B")).not.toBeInTheDocument();
    expect(screen.getByText("55 Hanson Place #2C")).toBeInTheDocument();
  });

  it("shows nearby crime with the counts behind it", async () => {
    mockFetch({
      "GET /api/listings": [
        view({ score: 80, safety: { level: "high", percentile: 90, penalty: 4, notes: ["40 violent crimes and 120 felonies reported within 400 m"] } },
          { id: 1, address: "1000 Bergen Street #4B" }),
        view({ score: 70, safety: { level: "unknown", percentile: null, penalty: 0, notes: ["Nearby crime not checked yet"] } },
          { id: 2, address: "55 Hanson Place #2C" }),
      ],
    });
    render(<ListingsTab version={0} />);
    const row = (await screen.findByText("1000 Bergen Street #4B")).closest("tr")!;
    const badge = within(row).getByText(/High/);
    expect(badge).toHaveAttribute("title", expect.stringContaining("40 violent crimes"));
    expect(within(row).getByText("−4")).toBeInTheDocument();
    const other = screen.getByText("55 Hanson Place #2C").closest("tr")!;
    expect(within(other).getByText("Not checked")).toBeInTheDocument();
  });
});
