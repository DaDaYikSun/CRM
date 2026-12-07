// @vitest-environment jsdom
import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, expect, it, vi } from "vitest";
import { ApiError } from "@/lib/api/client";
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

it("S-08 응답을 잃은 뒤 고쳐 다시 저장해도 같은 키로 보내고, 이미 저장됐으면(409) 저장된 보호자 상세로 간다 (#635)", async () => {
  vi.mocked(fetchBreeds).mockResolvedValue([]);
  vi.mocked(fetchCoatTypes).mockResolvedValue([]);
  vi.mocked(checkPhone).mockResolvedValue({ exists: false, guardians: [] });
  const changed = "이미 저장된 내용이 있어 화면을 새로 불러왔습니다. 고칠 것이 있으면 저장된 기록에서 고쳐 주세요.";
  vi.mocked(registerGuardian)
    .mockRejectedValueOnce(new TypeError("Failed to fetch")) // 서버는 저장했는데 응답이 끊김
    .mockRejectedValueOnce(new ApiError(409, "IDEMPOTENCY_BODY_CHANGED", changed));
  const user = userEvent.setup();
  render(
    <RegisterForm
      initial={{ phone: "010-0000-0000", guardianName: "김보호", petName: "초코", birthDate: "2024-01-01", breedId: "1", coatTypeId: "1" }}
    />,
  );

  await user.click(screen.getByRole("button", { name: "저장" }));
  await screen.findByRole("button", { name: "다시 시도" });
  const petName = screen.getByLabelText(/아이 이름/);
  await user.clear(petName);
  await user.type(petName, "초코칩");
  // 같은 번호 보호자 중 가장 최근(처음 저장이 만든 보호자)으로 간다
  vi.mocked(checkPhone).mockResolvedValue({ exists: true, guardians: [{ guardianId: 2, name: "김보호", petCount: 1 }, { guardianId: 9, name: "김보호", petCount: 1 }] });
  await user.click(screen.getByRole("button", { name: "저장" }));

  await waitFor(() => expect(push).toHaveBeenCalledWith("/guardians/9?resaved=1"));
  const keys = vi.mocked(registerGuardian).mock.calls.map((c) => c[1]?.idempotencyKey);
  expect(keys[0]).toBeTruthy();
  expect(keys[1]).toBe(keys[0]);
  expect(registerGuardian).toHaveBeenCalledTimes(2);
  expect(screen.getByRole("button", { name: "저장" })).toHaveProperty("disabled", true);
});

it("S-08 응답을 잃은 뒤 전화번호를 고쳐 다시 저장해도, 409 뒤에는 응답을 잃었을 때 보낸 번호로 보호자를 찾는다 (PR #656 리뷰)", async () => {
  vi.mocked(fetchBreeds).mockResolvedValue([]);
  vi.mocked(fetchCoatTypes).mockResolvedValue([]);
  vi.mocked(checkPhone).mockResolvedValue({ exists: false, guardians: [] });
  const changed = "이미 저장된 내용이 있어 화면을 새로 불러왔습니다. 고칠 것이 있으면 저장된 기록에서 고쳐 주세요.";
  vi.mocked(registerGuardian)
    .mockRejectedValueOnce(new TypeError("Failed to fetch")) // 010-0000-0000으로 저장됐는데 응답이 끊김
    .mockRejectedValueOnce(new ApiError(409, "IDEMPOTENCY_BODY_CHANGED", changed));
  const user = userEvent.setup();
  render(
    <RegisterForm
      initial={{ phone: "010-0000-0000", guardianName: "김보호", petName: "초코", birthDate: "2024-01-01", breedId: "1", coatTypeId: "1" }}
    />,
  );

  await user.click(screen.getByRole("button", { name: "저장" }));
  await screen.findByRole("button", { name: "다시 시도" });
  const phone = screen.getByLabelText(/전화번호/);
  await user.clear(phone);
  await user.type(phone, "010-0000-0001");
  // 새 번호에는 다른 보호자(5)가 있고, 처음 저장이 만든 보호자(9)는 옛 번호에 있다
  vi.mocked(checkPhone).mockImplementation(async (digits: string) =>
    digits === "01000000000"
      ? { exists: true, guardians: [{ guardianId: 9, name: "김보호", petCount: 1 }] }
      : { exists: true, guardians: [{ guardianId: 5, name: "다른보호", petCount: 1 }] },
  );
  await user.click(screen.getByRole("button", { name: "저장" }));

  await waitFor(() => expect(push).toHaveBeenCalledWith("/guardians/9?resaved=1"));
  expect(push).not.toHaveBeenCalledWith("/guardians/5?resaved=1");
});
