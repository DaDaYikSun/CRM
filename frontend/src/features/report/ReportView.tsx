"use client";

import { Button } from "@/components/ui/Button";
import { ErrorState } from "@/components/ui/ErrorState";
import { KIND_LABEL, PET_COPY } from "@/features/pet/petRules";
import { ageLabel } from "@/features/search/age";
import { fetchReport } from "@/lib/api/report";
import { useQueryWithRetry } from "@/lib/hooks/useQueryWithRetry";
import { formatHospitalPhone } from "@/lib/utils/phone";
import { REPORT_COPY, isPastDue, pastDueNote, scheduleItemName, scheduleStatus } from "./reportRules";
import styles from "./report.module.css";

// S-10 아이 일정 요약 리포트 (FR-RPT-001 · 002, POL-RPT-001~003, 화면 설계 SCR-S10-01~07).
// 담는 항목 · 제목 · 기간 · 아래 문구는 서버가 리포트 양식대로 준다 (꺼 둔 항목은 null → 칸을 그리지 않는다).
// 진료 내용 · 메모는 받지도 않는다 (POL-RPT-002). 미용사는 서버가 403, 화면은 미들웨어가 막는다 (POL-ACC-011).
export function ReportView({ petId }: { petId: number }) {
  const { data, failure, loading, retry } = useQueryWithRetry(() => fetchReport(petId), [petId]);

  if (failure) return <ErrorState message={failure.message} onRetry={failure.retry ? retry : undefined} />;
  // 로딩 문구는 정책에 없다: 글자 없이 aria-busy만 (S-07과 같음)
  if (loading || !data) return <div className={styles.loading} aria-busy="true" />;

  const { petInfo, nextSchedules, history, contactSummary } = data.sections;
  const today = data.issuedOn;
  const hospitalPhone = formatHospitalPhone(data.hospital.phone);

  return (
    <div className={styles.screen}>
      <div className={styles.toolbar}>
        <p className={styles.guide}>{REPORT_COPY.guide}</p>
        <Button onClick={() => window.print()}>출력</Button>
      </div>

      <article className={styles.sheet}>
        <header className={styles.header}>
          <p className={styles.hospital}>{data.hospital.name}</p>
          <h1 className={styles.title}>{data.title}</h1>
          <p className={styles.meta}>
            발행일 {data.issuedOn} · 보호자 {data.guardianName}
          </p>
        </header>

        {petInfo && (
          <section className={styles.section} aria-label="아이 정보">
            <h2 className={styles.sectionTitle}>아이 정보</h2>
            <dl className={styles.info}>
              <dt>품종</dt>
              <dd>{petInfo.breedName}</dd>
              <dt>생년월일</dt>
              <dd>
                {petInfo.birthDate} ({ageLabel(petInfo.birthDate, today)})
                {petInfo.birthDateEstimated && ` · ${PET_COPY.birthEstimated}`}
              </dd>
              <dt>털 유형</dt>
              <dd>{petInfo.coatTypeName}</dd>
              {petInfo.groomIntervalDays !== null && (
                <>
                  <dt>개인 미용 주기</dt>
                  <dd>{petInfo.groomIntervalDays}일</dd>
                </>
              )}
            </dl>
          </section>
        )}

        {nextSchedules && (
          <section className={styles.section} aria-label="다음 예정일">
            <h2 className={styles.sectionTitle}>다음 예정일</h2>
            {nextSchedules.length === 0 ? (
              <p className={styles.empty}>{REPORT_COPY.empty}</p>
            ) : (
              <table className={styles.table}>
                <thead>
                  <tr><th>항목</th><th>예정일</th><th>상태</th></tr>
                </thead>
                <tbody>
                  {nextSchedules.map((s, i) => (
                    <tr key={i}>
                      <td>{scheduleItemName(s)}</td>
                      <td>{s.dueDate}</td>
                      <td>{scheduleStatus(s, today)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
            {nextSchedules.some((s) => isPastDue(s, today)) && <p className={styles.note}>{pastDueNote(hospitalPhone)}</p>}
          </section>
        )}

        {history && (
          <section className={styles.section} aria-label="지난 접종 · 미용">
            <h2 className={styles.sectionTitle}>지난 접종 · 미용</h2>
            {history.length === 0 ? (
              <p className={styles.empty}>{REPORT_COPY.empty}</p>
            ) : (
              <table className={styles.table}>
                <thead>
                  <tr><th>날짜</th><th>구분</th><th>내용</th></tr>
                </thead>
                <tbody>
                  {history.map((h, i) => (
                    <tr key={i}>
                      <td>{h.date}</td>
                      <td>{KIND_LABEL[h.serviceType]}</td>
                      <td>{h.summary}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </section>
        )}

        {contactSummary && (
          <section className={styles.section} aria-label="병원에서 드린 안내">
            <h2 className={styles.sectionTitle}>병원에서 드린 안내</h2>
            {contactSummary.length === 0 ? (
              <p className={styles.empty}>{REPORT_COPY.empty}</p>
            ) : (
              <table className={styles.table}>
                <thead>
                  <tr><th>날짜</th><th>내용</th></tr>
                </thead>
                <tbody>
                  {contactSummary.map((c, i) => (
                    <tr key={i}>
                      <td>{c.date}</td>
                      <td>{c.summary}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </section>
        )}

        <footer className={styles.footer}>
          {data.footerNote && <p>{data.footerNote}</p>}
          <p className={styles.hospitalPhone}>
            {data.hospital.name} {hospitalPhone}
          </p>
        </footer>
      </article>
    </div>
  );
}
