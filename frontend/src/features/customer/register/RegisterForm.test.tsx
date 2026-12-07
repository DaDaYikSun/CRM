// @vitest-environment jsdom
import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, expect, it, vi } from "vitest";
import { ApiError } from "@/lib/api/client";
import { addPetToGuardian, checkPhone, fetchBreeds, fetchCoatTypes, registerGuardian } from "@/lib/api/customer";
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

it("S-08 응답을 잃은 뒤 고쳐 다시 저장해도 같은 키로 보내고, 이미 저장됐으면(409) 처음 요청을 다시 보내 받은 보호자 상세로 간다 (#635)", async () => {
  vi.mocked(fetchBreeds).mockResolvedValue([]);
  vi.mocked(fetchCoatTypes).mockResolvedValue([]);
  vi.mocked(checkPhone).mockResolvedValue({ exists: false, guardians: [] });
  const changed = "이미 저장된 내용이 있어 화면을 새로 불러왔습니다. 고칠 것이 있으면 저장된 기록에서 고쳐 주세요.";
  vi.mocked(registerGuardian)
    .mockRejectedValueOnce(new TypeError("Failed to fetch")) // 서버는 저장했는데 응답이 끊김
    .mockRejectedValueOnce(new ApiError(409, "IDEMPOTENCY_BODY_CHANGED", changed))
    .mockResolvedValueOnce({ guardianId: 9, petId: 7 }); // 처음 요청을 같은 키로 다시 보내면 서버가 기억한 결과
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
  await user.click(screen.getByRole("button", { name: "저장" }));

  await waitFor(() => expect(push).toHaveBeenCalledWith("/guardians/9?resaved=1"));
  const calls = vi.mocked(registerGuardian).mock.calls;
  expect(calls).toHaveLength(3);
  expect(calls[0][1]?.idempotencyKey).toBeTruthy();
  expect(new Set(calls.map((c) => c[1]?.idempotencyKey)).size).toBe(1);
  expect(calls[2][0]).toEqual(calls[0][0]); // 고친 '초코칩'이 아니라 처음 보낸 '초코'
  expect(screen.getByRole("button", { name: "저장" })).toHaveProperty("disabled", true);
});

it("S-08 409 뒤 처음 요청을 다시 보내도 끊기면, 다른 보호자로 가지 않고 저장 실패와 [다시 시도]를 남긴다 (PR #656 리뷰)", async () => {
  vi.mocked(fetchBreeds).mockResolvedValue([]);
  vi.mocked(fetchCoatTypes).mockResolvedValue([]);
  vi.mocked(checkPhone).mockResolvedValue({ exists: true, guardians: [{ guardianId: 5, name: "다른보호", petCount: 1 }] });
  vi.mocked(registerGuardian)
    .mockRejectedValueOnce(new TypeError("Failed to fetch"))
    .mockRejectedValueOnce(new ApiError(409, "IDEMPOTENCY_BODY_CHANGED", "이미 저장됨"))
    .mockRejectedValueOnce(new TypeError("Failed to fetch"));
  const user = userEvent.setup();
  render(
    <RegisterForm
      initial={{ phone: "010-0000-0000", guardianName: "김보호", petName: "초코", birthDate: "2024-01-01", breedId: "1", coatTypeId: "1" }}
    />,
  );

  await user.click(screen.getByRole("button", { name: "저장" }));
  await screen.findByRole("button", { name: "다시 시도" });
  await user.click(screen.getByRole("button", { name: "다시 시도" }));

  await waitFor(() => expect(registerGuardian).toHaveBeenCalledTimes(3));
  expect(await screen.findByRole("button", { name: "다시 시도" })).toBeTruthy();
  expect(push).not.toHaveBeenCalled();
});

it("S-08 409 뒤에는 409가 온 주소의 요청만 다시 보낸다: 새 보호자 등록을 잃은 뒤 기존 보호자에 아이 추가로 바꿨으면 등록은 다시 보내지 않는다 (PR #656 리뷰)", async () => {
  vi.mocked(fetchBreeds).mockResolvedValue([]);
  vi.mocked(fetchCoatTypes).mockResolvedValue([]);
  vi.mocked(checkPhone).mockImplementation(async (digits: string) =>
    digits === "01000000001"
      ? { exists: true, guardians: [{ guardianId: 4, name: "김보호", petCount: 1 }] }
      : { exists: false, guardians: [] },
  );
  vi.mocked(registerGuardian).mockRejectedValueOnce(new TypeError("Failed to fetch")); // 서버에 닿지 않음
  vi.mocked(addPetToGuardian)
    .mockRejectedValueOnce(new TypeError("Failed to fetch")) // 저장됐는데 응답이 끊김
    .mockRejectedValueOnce(new ApiError(409, "IDEMPOTENCY_BODY_CHANGED", "이미 저장됨"))
    .mockResolvedValueOnce({ petId: 8 });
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
  await user.click(await screen.findByRole("button", { name: "기존 보호자에 아이 추가" }));
  await user.click(screen.getByRole("button", { name: "저장" }));
  await waitFor(() => expect(addPetToGuardian).toHaveBeenCalledTimes(1));
  const petName = screen.getByLabelText(/아이 이름/);
  await user.clear(petName);
  await user.type(petName, "초코칩");
  await user.click(screen.getByRole("button", { name: "저장" }));

  await waitFor(() => expect(push).toHaveBeenCalledWith("/guardians/4?resaved=1"));
  expect(registerGuardian).toHaveBeenCalledTimes(1); // 잃은 새 보호자 등록은 다시 보내지 않는다
  expect(addPetToGuardian).toHaveBeenCalledTimes(3);
});
