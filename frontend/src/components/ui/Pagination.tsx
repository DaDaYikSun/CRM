import Link from "next/link";
import { useEffect, useRef, type ReactNode } from "react";
import { Button, buttonClassName } from "./Button";
import styles from "./Pagination.module.css";

// 목록 쪽 넘기기 (NFR-PERF-002, K16 ⑥, #549). 화면마다 따로 만들던 쪽 넘기기를 한 모양으로.
// 모양: 가운데 [맨 앞] 쪽 번호 5개 [맨 뒤] (#599, 류다연 결정 2026-12-04). 요약이 있으면 왼쪽에 둔다.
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

/** 보일 쪽 번호: 지금 쪽을 가운데 둔 count개. 앞 · 뒤 끝에서는 끝에 붙인다 (#599) */
export function pageWindow(page: number, last: number, count = 5): number[] {
  const size = Math.min(count, last);
  const start = Math.min(Math.max(1, page - Math.floor(count / 2)), last - size + 1);
  return Array.from({ length: size }, (_, i) => start + i);
}

/** 넘길 쪽이 없으면(한 쪽뿐) 아무것도 그리지 않는다 */
export function Pagination({ page, total, size, onChange, href, disabled, summary, label = "쪽 넘기기" }: PaginationProps) {
  const { prev, next, last } = pagerState(page, total, size);
  // 번호 · 맨 앞 · 맨 뒤로 쪽을 바꾸면 누른 버튼이 '지금 쪽' 표시로 바뀌거나 막혀 포커스가 사라진다.
  // 이 쪽 넘기기에서 바꾼 경우에만 포커스를 지금 쪽 표시로 옮긴다 (PR #601 CodeRabbit 리뷰, 키보드 이동)
  const navRef = useRef<HTMLElement>(null);
  const moved = useRef(false);
  // 새 쪽을 부르는 동안 total을 모르면(last null) 지금 쪽 표시가 없다: 그동안은 남은 버튼이나 nav에 두고, 표시가 생기면 옮긴다 (PR #601 리뷰)
  useEffect(() => {
    const nav = navRef.current;
    if (!moved.current || !nav) return;
    const current = nav.querySelector<HTMLElement>('[aria-current="page"]');
    if (current) moved.current = false;
    (current ?? nav.querySelector<HTMLElement>("a[href], button:not(:disabled)") ?? nav).focus();
  }, [page, last]);
  if (prev === null && next === null && !summary) return null;

  const step = (to: number | null, text: string, ariaLabel?: string) => {
    if (href) {
      return to === null ? (
        <span className={`${buttonClassName("ghost", "sm")} ${styles.off}`} aria-disabled="true" aria-label={ariaLabel}>
          {text}
        </span>
      ) : (
        <Link href={href(to)} className={buttonClassName("ghost", "sm")} aria-label={ariaLabel}>
          {text}
        </Link>
      );
    }
    return (
      <Button variant="ghost" size="sm" disabled={disabled || to === null} onClick={() => to !== null && onChange?.(to)} aria-label={ariaLabel}>
        {text}
      </Button>
    );
  };

  // 전체 수를 모르면(조회 실패) 번호를 낼 수 없어 이전 쪽으로 가는 버튼만 둔다
  const controls =
    last === null ? (
      prev !== null && step(prev, "이전")
    ) : (
      (prev !== null || next !== null) && (
        <>
          {step(page > 1 ? 1 : null, "맨 앞", "맨 앞 쪽")}
          {pageWindow(Math.min(page, last), last).map((n) =>
            n === page ? (
              <span key={n} className={`${buttonClassName("primary", "sm")} ${styles.num}`} aria-current="page" aria-label={`${n}쪽, 지금 쪽`} tabIndex={-1}>
                {n}
              </span>
            ) : (
              <span key={n} className={styles.numWrap}>
                {step(n, String(n), `${n}쪽`)}
              </span>
            ),
          )}
          {step(page < last ? last : null, "맨 뒤", "맨 뒤 쪽")}
        </>
      )
    );

  return (
    <nav
      ref={navRef}
      tabIndex={-1}
      className={styles.pager}
      aria-label={label}
      onClick={(e) => {
        if ((e.target as Element).closest("a[href], button:not(:disabled)")) moved.current = true;
      }}
      // 기다리는 동안 사용자가 포커스를 밖으로 옮기면 옮기기 예약을 취소한다. 버튼이 사라져 빠진 경우(relatedTarget 없음)는 그대로 (PR #601 리뷰)
      onBlur={(e) => {
        if (e.relatedTarget && !e.currentTarget.contains(e.relatedTarget)) moved.current = false;
      }}
    >
      <span className={styles.summary}>{summary}</span>
      <span className={styles.controls}>{controls}</span>
    </nav>
  );
}
