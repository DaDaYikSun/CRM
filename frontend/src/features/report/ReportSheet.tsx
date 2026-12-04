import Image from "next/image";
import { KIND_LABEL, PET_COPY } from "@/features/pet/petRules";
import { ageLabel } from "@/features/search/age";
import type { ReportResponse } from "@/lib/api/report";
import { formatHospitalPhone } from "@/lib/utils/phone";
import { REPORT_COPY, isPastDue, pastDueNote, scheduleItemName, scheduleStatus } from "./reportRules";
import styles from "./report.module.css";

// S-10 리포트의 A4 종이 한 장 (FR-RPT-001, POL-RPT-001~003). 데이터만 받아 그린다:
// S-10(ReportView)은 서버 응답을, B-05 리포트 양식 미리보기(#181, FR-ADM-009)는 예시 아이로 만든 값을 넘긴다.
// B-05 미리보기는 페이지에 이미 h1이 있어 제목을 h2로 낮춘다 (preview). S-10 인쇄는 h1 그대로.
export function ReportSheet({ data, preview = false }: { data: ReportResponse; preview?: boolean }) {
  const { petInfo, nextSchedules, history, contactSummary } = data.sections;
  const today = data.issuedOn;
  const hospitalPhone = formatHospitalPhone(data.hospital.phone);
  const Title = preview ? "h2" : "h1";

  return (
    <article className={styles.sheet}>
      {/* 워터마크: 돌아올개 마크 그림 (#568, 정책 4-4). 꾸밈이라 읽는 순서에서는 빼고, 인쇄에도 나오게 바로 불러온다.
          사이드바용 dolaolgae-mark.png는 선이 흰색이라 흰 종이에서 안 보여 청록 선 그림을 쓴다 (#593) */}
      <div className={styles.watermark} aria-hidden="true">
        <Image src="/brand/dolaolgae-mark-color.png" alt="" width={600} height={600} loading="eager" unoptimized />
      </div>
      <header className={styles.header}>
        <div>
          <p className={styles.hospital}>{data.hospital.name}</p>
          <Title className={styles.title}>{data.title}</Title>
        </div>
        <p className={styles.meta}>
          발행일 {data.issuedOn} · 보호자 {data.guardianName}
        </p>
      </header>

      {petInfo && (
        <section className={styles.section} aria-label="아이 정보">
          <h2 className={styles.sectionTitle}>아이 정보</h2>
          {/* 캔버스 정보 칸 (#394): 이름 · 값 한 쌍을 div로 묶는다 (dl 안 div 묶음은 HTML 허용) */}
          <dl className={styles.info}>
            <div className={styles.tile}>
              <dt>품종</dt>
              <dd>{petInfo.breedName}</dd>
            </div>
            <div className={styles.tile}>
              <dt>생년월일</dt>
              <dd>
                {petInfo.birthDate} ({ageLabel(petInfo.birthDate, today)})
                {petInfo.birthDateEstimated && ` · ${PET_COPY.birthEstimated}`}
              </dd>
            </div>
            <div className={styles.tile}>
              <dt>털 유형</dt>
              <dd>{petInfo.coatTypeName}</dd>
            </div>
            {petInfo.groomIntervalDays !== null && (
              <div className={styles.tile}>
                <dt>개인 미용 주기</dt>
                <dd>{petInfo.groomIntervalDays}일</dd>
              </div>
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
                    <td className={styles.strong}>{s.dueDate}</td>
                    <td className={isPastDue(s, today) ? styles.pastDue : undefined}>{scheduleStatus(s, today)}</td>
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

      {data.careNote && (
        <section className={styles.section} aria-label={REPORT_COPY.careTitle}>
          <h2 className={styles.sectionTitle}>{REPORT_COPY.careTitle}</h2>
          <p className={styles.careNote}>{data.careNote}</p>
        </section>
      )}

      <footer className={styles.footer}>
        {data.footerNote && <p>{data.footerNote}</p>}
        <p className={styles.hospitalPhone}>
          {data.hospital.name} {hospitalPhone}
        </p>
      </footer>
    </article>
  );
}
