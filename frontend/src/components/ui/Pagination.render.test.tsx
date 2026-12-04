// @vitest-environment jsdom
import { cleanup, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { useState } from "react";
import { afterEach, expect, it, vi } from "vitest";
import { Pagination } from "./Pagination";

afterEach(cleanup);

it("맨 앞 · 번호 5개 · 맨 뒤, 지금 쪽은 aria-current (#599)", async () => {
  const onChange = vi.fn();
  render(<Pagination page={5} total={70} size={10} onChange={onChange} />);
  expect(screen.getByLabelText("5쪽, 지금 쪽").getAttribute("aria-current")).toBe("page");
  expect(screen.getAllByRole("button").map((b) => b.textContent)).toEqual(["맨 앞", "3", "4", "6", "7", "맨 뒤"]);
  await userEvent.click(screen.getByRole("button", { name: "3쪽" }));
  await userEvent.click(screen.getByRole("button", { name: "맨 앞 쪽" }));
  await userEvent.click(screen.getByRole("button", { name: "맨 뒤 쪽" }));
  expect(onChange.mock.calls).toEqual([[3], [1], [7]]);
});

it("첫 쪽이면 맨 앞, 마지막 쪽이면 맨 뒤를 누를 수 없다. 주소 화면은 링크로 간다", () => {
  render(<Pagination page={1} total={25} size={10} href={(p) => `/x?page=${p}`} />);
  expect(screen.getByLabelText("맨 앞 쪽").getAttribute("aria-disabled")).toBe("true");
  expect(screen.getByRole("link", { name: "3쪽" }).getAttribute("href")).toBe("/x?page=3");
  expect(screen.getByRole("link", { name: "맨 뒤 쪽" }).getAttribute("href")).toBe("/x?page=3");
});

it("번호로 쪽을 바꾸면 포커스가 지금 쪽 표시로 간다 (PR #601 리뷰)", async () => {
  function Stateful() {
    const [page, setPage] = useState(5);
    return <Pagination page={page} total={70} size={10} onChange={setPage} />;
  }
  render(<Stateful />);
  await userEvent.click(screen.getByRole("button", { name: "4쪽" }));
  expect(document.activeElement).toBe(screen.getByLabelText("4쪽, 지금 쪽"));
  await userEvent.click(screen.getByRole("button", { name: "맨 뒤 쪽" }));
  expect(document.activeElement).toBe(screen.getByLabelText("7쪽, 지금 쪽"));
});

it("새 쪽을 부르는 동안(total 모름)에도 포커스를 잃지 않고, 숫자가 오면 지금 쪽으로 (PR #601 리뷰)", async () => {
  const { rerender } = render(<Pagination page={5} total={70} size={10} onChange={() => {}} />);
  await userEvent.click(screen.getByRole("button", { name: "4쪽" }));
  rerender(<Pagination page={4} total={null} size={10} onChange={() => {}} />);
  expect(document.activeElement).toBe(screen.getByRole("button", { name: "이전" }));
  rerender(<Pagination page={4} total={70} size={10} onChange={() => {}} />);
  expect(document.activeElement).toBe(screen.getByLabelText("4쪽, 지금 쪽"));
});

it("기다리는 동안 포커스를 밖으로 옮겼으면 숫자가 와도 빼앗지 않는다 (PR #601 리뷰)", async () => {
  const pager = (total: number | null, page: number) => (
    <>
      <input aria-label="밖" />
      <Pagination page={page} total={total} size={10} onChange={() => {}} />
    </>
  );
  const { rerender } = render(pager(70, 5));
  await userEvent.click(screen.getByRole("button", { name: "4쪽" }));
  rerender(pager(null, 4));
  await userEvent.click(screen.getByLabelText("밖"));
  rerender(pager(70, 4));
  expect(document.activeElement).toBe(screen.getByLabelText("밖"));
});
