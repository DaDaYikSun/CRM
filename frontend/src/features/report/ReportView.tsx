"use client";

import { Button } from "@/components/ui/Button";
import { ErrorState } from "@/components/ui/ErrorState";
import { fetchReport } from "@/lib/api/report";
import { useQueryWithRetry } from "@/lib/hooks/useQueryWithRetry";
import { ReportSheet } from "./ReportSheet";
import { REPORT_COPY } from "./reportRules";
import styles from "./report.module.css";

// S-10 아이 일정 요약 리포트 (FR-RPT-001 · 002, POL-RPT-001~003, 화면 설계 SCR-S10-01~07).
// 담는 항목 · 제목 · 기간 · 아래 문구는 서버가 리포트 양식대로 준다 (꺼 둔 항목은 null → 칸을 그리지 않는다).
// 진료 내용 · 메모는 받지도 않는다 (POL-RPT-002). 미용사는 서버가 403, 화면은 미들웨어가 막는다 (POL-ACC-011).
// 종이 부분은 ReportSheet: B-05 리포트 양식 미리보기(#181)도 같은 것을 쓴다.
export function ReportView({ petId }: { petId: number }) {
  const { data, failure, loading, retry } = useQueryWithRetry(() => fetchReport(petId), [petId]);

  if (failure) return <ErrorState message={failure.message} onRetry={failure.retry ? retry : undefined} />;
  // 로딩 문구는 정책에 없다: 글자 없이 aria-busy만 (S-07과 같음)
  if (loading || !data) return <div className={styles.loading} aria-busy="true" />;

  return (
    <div className={styles.screen}>
      <div className={styles.toolbar}>
        <p className={styles.guide}>{REPORT_COPY.guide}</p>
        <Button onClick={() => window.print()}>출력</Button>
      </div>

      <ReportSheet data={data} />
    </div>
  );
}
