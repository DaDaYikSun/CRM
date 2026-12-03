"use client";

import { useEffect, useRef, useState, type FormEvent } from "react";
import Link from "next/link";
import { ErrorState } from "@/components/ui/ErrorState";
import { searchPreview, type SearchItem } from "@/lib/api/search";
import { SearchResultRow } from "./SearchResultRow";
import { getRecentPets, rememberPet } from "./recentPets";
import { registerHref } from "./registerHref";
import styles from "./search.module.css";

/** 입력을 멈추고 이 시간 뒤에 부른다. 응답까지 합쳐 0.5초 안 (NFR-PERF-003) */
const DEBOUNCE_MS = 250;

/** 정책 4-4 S-05 검색창 자리 글자 */
export const SEARCH_PLACEHOLDER = "보호자 · 아이 이름, 번호 뒤 4자리, 초성";
/** 정책 4-4 S-05 빈 검색창을 눌렀을 때 [제안] (FR-SRCH-005, #442) */
export const RECENT_TITLE = "최근 본 아이";

// 상단 검색창 (TopBar 검색 자리). 입력 중 드롭다운 미리보기. 결과 페이지(S-05)는 없앴다 (#464): Enter는 미리보기를 다시 연다.
// 결과가 없으면 미리보기 안에서 '새로 등록'으로 보낸다 (SCR-S05-05 문구 그대로, 관리자 · 데스크만).
export function SearchBox({ canRegister }: { canRegister: boolean }) {
  const [q, setQ] = useState("");
  // 마지막으로 받은 결과와 그 검색어. 새 결과를 기다리는 동안 흐리게 남겨 둔다 (#442). 빈 결과 문구도 그 검색어로 쓴다
  const [result, setResult] = useState<{ q: string; items: SearchItem[] } | null>(null);
  const [attempt, setAttempt] = useState(0);
  const [loading, setLoading] = useState(false); // 최신 검색어의 응답을 기다리는 중 (요청 기준, 검색어 비교 아님)
  const [failed, setFailed] = useState(false);
  const [open, setOpen] = useState(false);
  const box = useRef<HTMLFormElement>(null);

  useEffect(() => {
    if (!q.trim()) {
      setLoading(false);
      return;
    }
    setLoading(true);
    let stale = false;
    const timer = setTimeout(() => {
      searchPreview(q)
        .then((r) => {
          if (stale) return;
          setResult({ q: q.trim(), items: r });
          setLoading(false);
          setFailed(false);
        })
        .catch(() => {
          if (stale) return;
          setResult(null);
          setLoading(false);
          setFailed(true);
        });
    }, DEBOUNCE_MS);
    return () => {
      stale = true;
      clearTimeout(timer);
    };
  }, [q, attempt]);

  useEffect(() => {
    const close = (e: MouseEvent) => {
      if (box.current && !box.current.contains(e.target as Node)) setOpen(false);
    };
    document.addEventListener("mousedown", close);
    return () => document.removeEventListener("mousedown", close);
  }, []);

  function submit(e: FormEvent) {
    e.preventDefault();
    setOpen(true);
    if (failed) setAttempt((n) => n + 1); // 실패 뒤 Enter는 같은 검색어로 다시 부른다
  }

  const query = q.trim();
  const show = open && query !== "" && (failed || result !== null);
  const pending = loading && result !== null;
  const recent = open && query === "" ? getRecentPets() : [];
  const items = result?.items ?? [];
  const shownQ = result?.q ?? query;

  return (
    <form ref={box} className={styles.box} onSubmit={submit} role="search">
      <input
        className={styles.input}
        type="search"
        value={q}
        placeholder={SEARCH_PLACEHOLDER}
        aria-label="통합 검색"
        onChange={(e) => {
          setQ(e.target.value);
          setFailed(false);
          setOpen(true);
        }}
        onFocus={() => setOpen(true)}
      />
      <svg className={styles.icon} width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" aria-hidden="true">
        <circle cx="11" cy="11" r="7" />
        <path d="m20 20-3.5-3.5" />
      </svg>
      {recent.length > 0 && (
        <div className={styles.dropdown} onClick={() => setOpen(false)}>
          <p className={styles.recentTitle}>{RECENT_TITLE}</p>
          {recent.map((it) => (
            <SearchResultRow key={it.petId} item={it} compact onOpen={rememberPet} />
          ))}
        </div>
      )}
      {show && (
        <div
          className={pending && !failed ? `${styles.dropdown} ${styles.pending}` : styles.dropdown}
          aria-busy={pending}
          onClick={() => setOpen(false)}
        >
          {failed ? (
            // 결과 페이지가 없어진 뒤로 같은 검색어를 다시 부를 곳은 여기뿐이다 (POL-ERR-001, PR #466 CodeRabbit 리뷰)
            <div onClick={(e) => e.stopPropagation()}>
              <ErrorState onRetry={() => setAttempt((n) => n + 1)} />
            </div>
          ) : items.length > 0 ? (
            <>
              {items.map((it) => <SearchResultRow key={it.petId} item={it} compact onOpen={rememberPet} />)}
              {/* 서버 미리보기 상한 5건(SearchService.PREVIEW_SIZE)이 차면 더 있을 수 있다: 정책 4-2 '검색 결과 많음' */}
              {items.length >= 5 && <p className={styles.many}>번호 뒤 4자리를 함께 넣으면 더 빨리 찾을 수 있습니다.</p>}
            </>
          ) : (
            <div role="status" className={styles.empty}>
              <p className={styles.emptyText}>검색 결과 0건</p>
              {canRegister && (
                <>
                  <p className={styles.emptyText}>&apos;{shownQ}&apos;로 찾은 보호자가 없습니다. 새로 등록할까요?</p>
                  <Link href={registerHref(shownQ)}>새로 등록</Link>
                  <p className={styles.guide}>검색어가 번호면 전화번호 칸에, 이름이면 이름 칸에 미리 채웁니다.</p>
                </>
              )}
            </div>
          )}
        </div>
      )}
    </form>
  );
}
