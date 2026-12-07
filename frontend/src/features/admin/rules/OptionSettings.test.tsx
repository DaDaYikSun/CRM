// @vitest-environment jsdom
import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, expect, it, vi } from "vitest";
import { ApiError } from "@/lib/api/client";
import { createBreed, listBreeds, listCoatTypes } from "@/lib/api/admin";
import { OptionSettings } from "./OptionSettings";

// B-03 품종 추가: 응답을 잃은 뒤 이름을 고쳐 다시 추가해도 같은 키라 품종이 하나 더 생기지 않는다 (#635, PR #656 리뷰)
vi.mock("@/lib/api/admin", () => ({
  listBreeds: vi.fn(),
  listCoatTypes: vi.fn(),
  createBreed: vi.fn(),
  updateBreed: vi.fn(),
  updateCoatType: vi.fn(),
}));

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

it("품종 추가는 응답을 잃은 뒤 고쳐 다시 보내도 같은 키, 이미 저장됐으면(409) 목록을 다시 불러오고 입력을 비운다", async () => {
  vi.mocked(listBreeds).mockResolvedValue([]);
  vi.mocked(listCoatTypes).mockResolvedValue([]);
  const changed = "이미 저장된 내용이 있어 화면을 새로 불러왔습니다. 고칠 것이 있으면 저장된 기록에서 고쳐 주세요.";
  vi.mocked(createBreed)
    .mockRejectedValueOnce(new TypeError("Failed to fetch")) // 서버는 '푸들'을 저장했는데 응답이 끊김
    .mockRejectedValueOnce(new ApiError(409, "IDEMPOTENCY_BODY_CHANGED", changed));
  const user = userEvent.setup();
  render(<OptionSettings onDirtyChange={() => {}} />);
  await waitFor(() => expect(listBreeds).toHaveBeenCalledTimes(1));

  const name = screen.getByLabelText("새 품종 이름");
  await user.type(name, "푸들");
  await user.click(screen.getByRole("button", { name: "품종 추가" }));
  await waitFor(() => expect(createBreed).toHaveBeenCalledTimes(1));
  await user.clear(name);
  await user.type(name, "토이푸들");
  await user.click(screen.getByRole("button", { name: "품종 추가" }));

  await screen.findByText(changed);
  const keys = vi.mocked(createBreed).mock.calls.map((c) => c[1]?.idempotencyKey);
  expect(keys[0]).toBeTruthy();
  expect(keys[1]).toBe(keys[0]);
  expect((name as HTMLInputElement).value).toBe("");
  await waitFor(() => expect(listBreeds).toHaveBeenCalledTimes(2));
});
