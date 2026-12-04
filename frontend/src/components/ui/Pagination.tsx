import Link from "next/link";
import type { ReactNode } from "react";
import { Button, buttonClassName } from "./Button";
import styles from "./Pagination.module.css";

// 목록 쪽 넘기기 (NFR-PERF-002, K16 ⑥, #549). 화면마다 따로 만들던 '이전 · n / 전체 · 다음'을 한 모양으로.
// 쪽 바꾸기는 화면이 한다: onChange(화면 상태) 또는 href(주소 ?page=에 남기는 화면) 중 하나를 넘긴다.

export interface PagerState {
  prev: number | null;
  next: number | null;
  /** 전체 쪽 수. 조회 실패로 모르면 null */
  last: number | null;
}

/**
 * total이 null이면(조회 실패) 요청한 쪽이 2 이상일 때 [이전]만 남긴다.
 * 마지막보다 큰 쪽이면 [이전]은 마지막 쪽으로 (서버는 빈 items와 total을 준다, #326).
 */
export function pagerState(page: number, total: number | null, size: number): PagerState {
  if (total === null) return { prev: page > 1 ? page - 1 : null, next: null, last: null };
  const last = Math.max(1, Math.ceil(total / size));
  return {
    prev: page > 1 ? Math.min(page - 1, last) : null,
    next: page < last ? page + 1 : null,
    last,
  };
}

export interface PaginationProps {
  page: number;
  total: number | null;
  size: number;
  onChange?: (page: number) => void;
  href?: (page: number) => string;
  /** 다음 쪽을 부르는 중이면 버튼을 막는다 (onChange일 때만) */
  disabled?: boolean;
  /** 왼쪽에 붙일 요약 (예: S-03 '1–10 / N가구 · 10개씩') */
  summary?: ReactNode;
  label?: string;
}

/** 넘길 쪽이 없으면(한 쪽뿐) 아무것도 그리지 않는다 */
export function Pagination({ page, total, size, onChange, href, disabled, summary, label = "쪽 넘기기" }: PaginationProps) {
  const { prev, next, last } = pagerState(page, total, size);
  if (prev === null && next === null && !summary) return null;

  const step = (to: number | null, text: string) => {
    if (href) {
      return to === null ? (
        <span className={`${buttonClassName("ghost", "sm")} ${styles.off}`} aria-disabled="true">
          {text}
        </span>
      ) : (
        <Link href={href(to)} className={buttonClassName("ghost", "sm")}>
          {text}
        </Link>
      );
    }
    return (
      <Button variant="ghost" size="sm" disabled={disabled || to === null} onClick={() => to !== null && onChange?.(to)}>
        {text}
      </Button>
    );
  };

  return (
    <nav className={styles.pager} aria-label={label}>
      {summary && <span className={styles.summary}>{summary}</span>}
      {(prev !== null || next !== null) && (
        <>
          {step(prev, "이전")}
          {last !== null && page <= last && (
            <span>
              {page} / {last}
            </span>
          )}
          {step(next, "다음")}
        </>
      )}
    </nav>
  );
}
