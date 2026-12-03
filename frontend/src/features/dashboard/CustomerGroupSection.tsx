"use client";

import { useEffect, useRef, useState } from "react";
import Link from "next/link";
import { Badge } from "@/components/ui/Badge";
import { ErrorState } from "@/components/ui/ErrorState";
import { getCustomerGroups, type CustomerGroups } from "@/lib/api/dashboard";
import { loadFailure, type Failure } from "@/lib/api/failure";
import { CUSTOMER_GROUP_COPY as COPY, groupFigures, riskMoreNote } from "./customerGroups";
import { METRICS_COPY } from "./metrics";
import styles from "./dashboard.module.css";

// S-02 고객 그룹 · 누락 위험 아이 (FR-DASH-006, #332). 읽기만 한다: 연락은 S-03 · S-04에서 남긴다.
// 다른 영역과 따로 불러서 한쪽이 실패해도 다른 쪽은 보인다.
export function CustomerGroupSection() {
  const [data, setData] = useState<CustomerGroups | null>(null);
  const [error, setError] = useState<Failure | null>(null);
  const [attempt, setAttempt] = useState(0);
  const heading = useRef<HTMLHeadingElement>(null);

  useEffect(() => {
    let stale = false;
    setError(null);
    getCustomerGroups()
      .then((d) => !stale && setData(d))
      .catch((e: unknown) => {
        if (stale) return;
        setData(null);
        setError(loadFailure(e));
      });
    return () => {
      stale = true;
    };
  }, [attempt]);

  return (
    <section className={`${styles.section} ${styles.panel}`} aria-labelledby="customer-group-heading">
      <div className={styles.panelHead}>
        <h2 id="customer-group-heading" ref={heading} tabIndex={-1} className={styles.sectionTitle}>
          {COPY.title}
        </h2>
        <p className={styles.note}>{COPY.guide}</p>
      </div>
      {error ? (
        <ErrorState
          message={error.message}
          onRetry={
            error.retry
              ? () => {
                  heading.current?.focus(); // [다시 시도]가 사라져도 포커스를 잃지 않게
                  setAttempt((n) => n + 1);
                }
              : undefined
          }
        />
      ) : data === null ? (
        <p className={styles.status} role="status" aria-busy="true">
          {METRICS_COPY.loading}
        </p>
      ) : (
        <>
          <ul className={styles.groupList}>
            {groupFigures(data.groups).map((f) => (
              <li key={f.key}>
                <strong>{f.label}</strong> {f.count}명
                <span className={styles.note}> {f.hint}</span>
              </li>
            ))}
          </ul>
          <div className={styles.panelHead}>
            <h3 className={styles.sectionTitle}>{COPY.riskTitle}</h3>
            <Badge tone={data.atRisk.total > 0 ? "danger" : "neutral"}>{data.atRisk.total}마리</Badge>
            <p className={styles.note}>{COPY.riskGuide}</p>
          </div>
          {data.atRisk.total === 0 ? (
            <p className={styles.empty}>{COPY.empty}</p>
          ) : (
            <>
              <div className={styles.tableScroll}>
                <table className={styles.table} aria-labelledby="customer-group-heading">
                  <thead>
                    <tr>
                      <th scope="col">아이</th>
                      <th scope="col">보호자</th>
                      <th scope="col">예정일</th>
                    </tr>
                  </thead>
                  <tbody>
                    {data.atRisk.items.map((r) => (
                      <tr key={r.petId}>
                        <th scope="row">
                          <Link href={`/pets/${r.petId}`}>{r.petName}</Link>
                        </th>
                        <td>{r.guardianName}</td>
                        <td>{r.dueDate}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
              {riskMoreNote(data.atRisk.total, data.atRisk.items.length) && (
                <p className={styles.note}>{riskMoreNote(data.atRisk.total, data.atRisk.items.length)}</p>
              )}
            </>
          )}
        </>
      )}
    </section>
  );
}
