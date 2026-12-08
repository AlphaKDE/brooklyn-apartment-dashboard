import { render, screen, within } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import CompareTab from "../components/CompareTab";
import { mockFetch } from "./fetchMock";
import { view } from "./fixtures";

const SETTINGS = {
  idealShare: 2500, maxShare: 2800, maxSoloRent: 3400, maxCommuteMin: 40, fullCommutePointsMin: 20,
  boroughs: "Brooklyn", requireWasherDryer: true, annualIncome: null, householdSize: 1, crimeWeight: 5,
};

describe("CompareTab", () => {
  it("compares solo and shared listings and the yearly difference", async () => {
    mockFetch({
      "GET /api/listings": [
        view({ score: 60, share: 3300 }, { id: 1, address: "1 Solo St", beds: 1, price: 3300 }),
        view({ score: 70, share: 2500 }, { id: 2, address: "2 Shared St", beds: 2, price: 5000 }),
        view({ score: 90, share: 2400 }, { id: 3, address: "3 Gone St", beds: 2, price: 4800, offMarket: true }),
        view(
          { score: 40, share: 3550, passes: false, reasons: ["share $3,550 over $3,400"] },
          { id: 4, address: "4 Pricey St", beds: 1, price: 3550 },
        ),
      ],
    });
    render(<CompareTab version={0} settings={SETTINGS} />);
    expect(await screen.findByText("1 Solo St")).toBeInTheDocument();
    expect(screen.getByText("2 Shared St")).toBeInTheDocument();
    expect(screen.queryByText("3 Gone St")).not.toBeInTheDocument(); // off the market
    expect(screen.getByText("$9,600/yr")).toBeInTheDocument(); // (3300 - 2500) * 12
    expect(screen.getByText("+$200/mo → 1 more")).toBeInTheDocument();
  });

  it("explains the empty solo side before 1BR alerts arrive", async () => {
    mockFetch({ "GET /api/listings": [view({ score: 70, share: 2500 }, { id: 2, beds: 2 })] });
    render(<CompareTab version={0} settings={SETTINGS} />);
    expect(await screen.findByText(/Your new 1BR alerts will fill this in/)).toBeInTheDocument();
    expect(within(screen.getByText(/can cost up to/).closest("div")!).getByText("$7,200/yr")).toBeInTheDocument();
  });
});
