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

  it("shows an empty state", async () => {
    mockFetch({ "GET /api/listings": [] });
    render(<ListingsTab version={0} />);
    expect(await screen.findByText(/No listings yet/)).toBeInTheDocument();
  });
});
