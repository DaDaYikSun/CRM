"use client";

import { useEffect, useRef, useState } from "react";
import Link from "next/link";
import { Badge } from "@/components/ui/Badge";
import { Button } from "@/components/ui/Button";
import { ErrorState } from "@/components/ui/ErrorState";
import { getWrongNumbers, type WrongNumberLine } from "@/lib/api/dashboard";
import { loadFailure, type Failure } from "@/lib/api/failure";
import type { PageData } from "@/types/common";
import { METRICS_COPY } from "./metrics";
import styles from "./dashboard.module.css";

// S-02 ④ 번호 오류 보호자 모음 (FR-DASH-004, 화면 설계 SCR-S02-02 ④, #170). 데스크도 본다 [M2].
// 칸: 보호자 · 번호(뒤 4자리) · 아이 · 번호 오류 기록(날짜 · 직원) · 마지막 확인. 보호자 이름 → S-06 (SCR-S02-07).
// ①②③과 따로 불러서 한쪽이 실패해도 다른 쪽은 보인다. 쪽은 주소가 아니라 이 영역 안에서만 바꾼다 (다른 영역을 다시 부르지 않게)
const GUIDE = "다음 방문 때 아이 상세에 번호 확인 배너가 뜹니다"; // 정책 4-4 S-02 '번호 오류 모음'

export function WrongNumberSection() {
  const [page, setPage] = useState(1);
  const [data, setData] = useState<PageData<WrongNumberLine> | null>(null);
  const [error, setError] = useState<Failure | null>(null);
  const [attempt, setAttempt] = useState(0);
  const heading = useRef<HTMLHeadingElement>(null);

  useEffect(() => {
    let stale = false;
    setError(null);
    getWrongNumbers(page)
      .then((d) => !stale && setData(d))
      .catch((e: unknown) => {
        if (stale) return;
        setData(null);
        setError(loadFailure(e));
      });
    return () => {
      stale = true;
    };
  }, [page, attempt]);

  const lastPage = data ? Math.max(1, Math.ceil(data.total / data.size)) : 1;
  // 보는 사이 다른 직원이 [확인함]을 눌러 마지막 쪽이 줄면 마지막 쪽으로 돌린다 (PR #298 CodeRabbit)
  useEffect(() => {
    if (data && data.total > 0 && page > lastPage) setPage(lastPage);
  }, [data, page, lastPage]);

  return (
    <section className={`${styles.section} ${styles.panel}`} aria-labelledby="wrong-number-heading">
      {/* 제목과 안내를 한 줄에 (디자인 캔버스 Main, #394) */}
      <div className={styles.panelHead}>
        <h2 id="wrong-number-heading" ref={heading} tabIndex={-1} className={styles.sectionTitle}>
          번호 오류 보호자 모음
        </h2>
        {/* 몇 명인지 제목 옆 배지 (디자인 캔버스 S-02, #398) */}
        {data && data.total > 0 && <Badge tone="danger">{data.total}명</Badge>}
        <p className={styles.note}>{GUIDE}</p>
      </div>
      {error ? (
        <ErrorState
          message={error.message}
          onRetry={
            error.retry
              ? () => {
                  heading.current?.focus(); // [다시 시도]가 사라져도 포커스를 잃지 않게 (PR #213 리뷰)
                  setAttempt((n) => n + 1);
                }
              : undefined
          }
        />
      ) : data === null ? (
        <div aria-busy="true" />
      ) : data.total === 0 ? (
        <p className={styles.empty}>{METRICS_COPY.empty}</p>
      ) : (
        <>
          {/* 표 이름은 위 제목(화면 설계 SCR-S02-02 ④ '번호 오류 보호자 모음')으로 한다. 정책 · 화면 설계에 없는 캡션 문구는 두지 않는다 (PR #298 리뷰) */}
          <div className={styles.tableScroll}>
            <table className={styles.table} aria-labelledby="wrong-number-heading">
              <thead>
                <tr>
                  <th scope="col">보호자</th>
                  <th scope="col">번호</th>
                  <th scope="col">아이</th>
                  <th scope="col">번호 오류 기록</th>
                  <th scope="col">마지막 확인</th>
                </tr>
              </thead>
              <tbody>
                {data.items.map((g) => (
                  <tr key={g.guardianId}>
                    <th scope="row">
                      <Link href={`/guardians/${g.guardianId}`}>{g.name}</Link>
                    </th>
                    <td>뒤 4자리 {g.phoneLast4}</td>
                    <td>{g.petNames.length > 0 ? g.petNames.join(", ") : "-"}</td>
                    <td>{g.wrongMarkedOn ? `${g.wrongMarkedOn} · ${g.wrongMarkedBy ?? "-"}` : "-"}</td>
                    <td>{g.phoneCheckedAt}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          {lastPage > 1 && (
            <nav className={styles.pager} aria-label="번호 오류 보호자 쪽">
              <Button size="sm" variant="ghost" disabled={page <= 1} onClick={() => setPage((p) => p - 1)}>
                이전
              </Button>{" "}
              {page} / {lastPage}{" "}
              <Button size="sm" variant="ghost" disabled={page >= lastPage} onClick={() => setPage((p) => p + 1)}>
                다음
              </Button>
            </nav>
          )}
        </>
      )}
    </section>
  );
}
