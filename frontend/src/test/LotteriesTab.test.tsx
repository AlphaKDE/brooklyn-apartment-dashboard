import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it } from "vitest";
import LotteriesTab from "../components/LotteriesTab";
import { mockFetch } from "./fetchMock";

const lottery = (id: string, eligible: boolean | null) => ({
  lotteryId: id, name: `Lottery ${id}`, borough: "Brooklyn", postcode: "11216", deadline: "2027-01-10",
  units: 10, studios: 2, oneBeds: 4, unitsInYourBand: eligible ? 3 : 0, eligible, url: `https://hc/${id}`,
});

describe("LotteriesTab", () => {
  it("shows your band and hides ineligible lotteries", async () => {
    mockFetch({
      "GET /api/lotteries": { amiPercent: 113.6, yourBand: "moderate", lotteries: [lottery("1", true), lottery("2", false)] },
    });
    render(<LotteriesTab version={0} hasIncome />);
    expect(await screen.findByText(/114% of AMI/)).toBeInTheDocument();
    expect(screen.getByText("moderate")).toBeInTheDocument();
    expect(screen.getByText("Lottery 1")).toBeInTheDocument();
    expect(screen.queryByText("Lottery 2")).not.toBeInTheDocument();
    await userEvent.click(screen.getByLabelText(/Only lotteries/));
    expect(screen.getByText("Lottery 2")).toBeInTheDocument();
  });

  it("asks for income when none is set", async () => {
    mockFetch({ "GET /api/lotteries": { amiPercent: null, yourBand: null, lotteries: [lottery("1", null)] } });
    render(<LotteriesTab version={0} hasIncome={false} />);
    expect(await screen.findByText(/Enter your income/)).toBeInTheDocument();
    expect(screen.getByText("Lottery 1")).toBeInTheDocument();
  });

  it("shows upstream errors", async () => {
    mockFetch({ "GET /api/lotteries": new Response(JSON.stringify({ error: "city site down" }), { status: 502 }) });
    render(<LotteriesTab version={0} hasIncome />);
    expect(await screen.findByText(/city site down/)).toBeInTheDocument();
  });
});
