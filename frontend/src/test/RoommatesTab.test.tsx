import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it } from "vitest";
import RoommatesTab from "../components/RoommatesTab";
import { mockFetch } from "./fetchMock";

describe("RoommatesTab", () => {
  it("adds a roommate", async () => {
    const calls = mockFetch({ "GET /api/roommates": [], "POST /api/roommates": { id: 1, name: "Sam", status: "lead" } });
    render(<RoommatesTab />);
    await userEvent.type(screen.getByLabelText("name"), "Sam");
    await userEvent.type(screen.getByLabelText("budget"), "2600");
    await userEvent.click(screen.getByRole("button", { name: "Add roommate" }));
    const post = calls.find((c) => c.method === "POST");
    expect(post?.body).toMatchObject({ name: "Sam", budget: 2600, status: "lead" });
  });

  it("updates status and deletes", async () => {
    const calls = mockFetch({
      "GET /api/roommates": [{ id: 4, name: "Ana", status: "lead", notes: "" }],
      "PUT /api/roommates/4": {},
      "DELETE /api/roommates/4": new Response(null, { status: 204 }),
    });
    render(<RoommatesTab />);
    await userEvent.selectOptions(await screen.findByLabelText("status for Ana"), "met");
    expect(calls.find((c) => c.method === "PUT")?.body).toMatchObject({ id: 4, status: "met" });
    await userEvent.click(screen.getByRole("button", { name: "Remove" }));
    expect(calls.some((c) => c.method === "DELETE" && c.path === "/api/roommates/4")).toBe(true);
  });
});
