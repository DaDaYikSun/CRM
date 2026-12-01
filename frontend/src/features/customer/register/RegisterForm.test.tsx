// @vitest-environment jsdom
import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, expect, it, vi } from "vitest";
import { checkPhone, fetchBreeds, fetchCoatTypes, registerGuardian } from "@/lib/api/customer";
import { RegisterForm } from "./RegisterForm";

// S-08 저장이 끝나면 새 아이 S-07로 가는 동안 [저장]을 끈다 (PR #340, K15 → #368)
const push = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({ useRouter: () => ({ push, back: vi.fn() }) }));
vi.mock("@/lib/api/customer", () => ({
  fetchBreeds: vi.fn(),
  fetchCoatTypes: vi.fn(),
  checkPhone: vi.fn(),
  registerGuardian: vi.fn(),
  addPetToGuardian: vi.fn(),
}));

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

it("S-08 등록 저장이 성공하면 새 아이 상세로 가고 [저장]이 꺼진다", async () => {
  vi.mocked(fetchBreeds).mockResolvedValue([]);
  vi.mocked(fetchCoatTypes).mockResolvedValue([]);
  vi.mocked(checkPhone).mockResolvedValue({ exists: false, guardians: [] });
  vi.mocked(registerGuardian).mockResolvedValue({ guardianId: 3, petId: 7 });
  const user = userEvent.setup();
  render(
    <RegisterForm
      initial={{
        phone: "010-0000-0000",
        guardianName: "김보호",
        petName: "초코",
        birthDate: "2024-01-01",
        breedId: "1",
        coatTypeId: "1",
      }}
    />,
  );

  const saveButton = screen.getByRole("button", { name: "저장" });
  expect(saveButton).toHaveProperty("disabled", false);
  await user.click(saveButton);

  await waitFor(() => expect(push).toHaveBeenCalledWith("/pets/7?registered=1"));
  expect(saveButton).toHaveProperty("disabled", true);
  expect(registerGuardian).toHaveBeenCalledTimes(1);
});
