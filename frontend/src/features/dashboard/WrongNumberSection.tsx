"use client";

import { useState } from "react";
import Link from "next/link";
import { Button } from "@/components/ui/Button";
import { ErrorState } from "@/components/ui/ErrorState";
import { getWrongNumbers } from "@/lib/api/dashboard";
import { useQueryWithRetry } from "@/lib/hooks/useQueryWithRetry";
import { WRONG_NUMBER_COPY, lastWrongNumberPage, wrongNumberHref } from "./wrongNumbers";
import styles from "./dashboard.module.css";

// S-02 ④ 번호 오류 보호자 모음 (FR-DASH-004, SCR-S02-02 · 04 · 06 · 07, #170). 관리자 · 데스크가 본다 (서버도 미용사 403).
// 표 열은 API 설계 3-8이 주는 값(보호자 · 번호 뒤 4자리 · 마지막 확인)만 둔다. 20개씩 (API 설계 1-3).
// 이름을 누르면 S-06 그 보호자로 간다. 거기서 번호를 고치면 상태가 OK가 되어 이 목록에서 빠진다 (POL-REG-008).
const COPY = WRONG_NUMBER_COPY;

export function WrongNumberSection() {
  const [page, setPage] = useState(1);
  const { data, failure, loading, retry } = useQueryWithRetry(() => getWrongNumbers(page), [page]);
  const last = data ? lastWrongNumberPage(data.total, data.size) : 1;

  return (
    <section className={styles.section} aria-labelledby="wrong-number-heading" aria-busy={loading}>
      <h2 id="wrong-number-heading" className={styles.sectionTitle}>
        {COPY.title}
      </h2>
      <p className={styles.note}>{COPY.guide}</p>
      {failure && !data && (
        <ErrorState message={failure.message} onRetry={failure.retry ? retry : undefined} retrying={loading} />
      )}
      {/* 로딩 문구는 정책에 없어 글자 없이 aria-busy만 둔다 (문구를 지어내지 않는다) */}
      {data && data.items.length === 0 && <p className={styles.empty}>{COPY.empty}</p>}
      {data && data.items.length > 0 && (
        <table className={styles.table}>
          <thead>
            <tr>
              <th scope="col">{COPY.columns.guardian}</th>
              <th scope="col">{COPY.columns.phone}</th>
              <th scope="col">{COPY.columns.checkedAt}</th>
            </tr>
          </thead>
          <tbody>
            {data.items.map((g) => (
              <tr key={g.guardianId}>
                <th scope="row">
                  <Link href={wrongNumberHref(g.guardianId)}>{g.name}</Link>
                </th>
                <td>{g.phoneLast4}</td>
                <td>{g.phoneCheckedAt}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
      {data && last > 1 && (
        <nav className={styles.periodPicker} aria-label={COPY.title}>
          <Button variant="secondary" size="sm" disabled={page <= 1 || loading} onClick={() => setPage(page - 1)}>
            이전
          </Button>
          <span>
            {page} / {last}
          </span>
          <Button variant="secondary" size="sm" disabled={page >= last || loading} onClick={() => setPage(page + 1)}>
            다음
          </Button>
        </nav>
      )}
    </section>
  );
}
