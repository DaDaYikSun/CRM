// B-05 리포트 양식 입력 검사 · 문구 · 미리보기 (#181, FR-ADM-009, POL-RPT-001 · 002, 화면 설계 SCR-B05-02 ~ 04).
// 문구는 정책 정의서 4-2 · 4-4 그대로. 서버도 같은 검사를 한다 (ReportTemplateService).
import type { ReportSections, ReportTemplate } from "@/lib/api/admin";
import type { ReportResponse } from "@/lib/api/report";

export const TEMPLATE_COPY = {
  /** 4-2 필수 항목 ("{항목}을(를) 입력해 주세요.") */
  titleRequired: "제목을(를) 입력해 주세요.",
  /** 4-2 REPORT_SECTION_REQUIRED */
  sectionRequired: "고른 항목이 없어 저장하지 못했습니다. 리포트에 담을 항목을 하나 이상 골라 주세요.",
} as const;

/** 제목 안의 칸 이름. 서버가 아이 이름으로 바꾼다 (POL-RPT-001, API 설계 3-9) */
export const PET_NAME_PLACEHOLDER = "{아이 이름}";

/** 컬럼 길이 (DB 4-13 title VARCHAR(50), footer_text VARCHAR(300)) */
export const TITLE_MAX = 50;
export const FOOTER_MAX = 300;

/** 담을 항목 4가지 이름 (FR-ADM-009 · POL-RPT-001 순서) */
export const SECTION_LABELS: { key: keyof ReportSections; label: string }[] = [
  { key: "petInfo", label: "아이 정보" },
  { key: "nextSchedules", label: "다음 예정일" },
  { key: "history", label: "지난 접종·미용" },
  { key: "contactSummary", label: "병원에서 드린 안내" },
];

/** 고를 수 없는 항목 (POL-RPT-002, 화면 설계 SCR-B05-02 꺼진 체크) */
export const LOCKED_SECTION_LABEL = "진료 내용·수의사 상담·홈케어 안내";

/**
 * 지난 이력 기간 선택지. [?] 정책에는 기본값(최근 1년)만 있다. 선택지는 화면 설계 SCR-B05-02 '제안'(최근 1년 / 최근 2년 / 전체)을 따랐다.
 * 'ALL' = 전체(historyMonths null, DB 4-13). DB에 다른 값이 있으면 그 값도 선택지에 더해 보여 준다 (periodOptions).
 */
const PERIODS: { months: number | null; label: string }[] = [
  { months: 12, label: "최근 1년" },
  { months: 24, label: "최근 2년" },
  { months: null, label: "전체" },
];

export function periodValue(months: number | null): string {
  return months === null ? "ALL" : String(months);
}

export function periodMonths(value: string): number | null {
  return value === "ALL" ? null : Number(value);
}

export function periodOptions(current: number | null): { value: string; label: string }[] {
  const list = PERIODS.some((p) => p.months === current) ? PERIODS : [...PERIODS, { months: current, label: `최근 ${current}개월` }];
  return list.map((p) => ({ value: periodValue(p.months), label: p.label }));
}

/** 서버에 보낼 모양. 제목 · 아래 안내 앞뒤 공백은 서버도 지운다. 빈 아래 안내는 null */
export function toInput(form: ReportTemplate): ReportTemplate {
  const footer = form.footerNote?.trim() ?? "";
  return { ...form, title: form.title.trim(), footerNote: footer === "" ? null : footer };
}

export function titleError(form: ReportTemplate): string | undefined {
  return form.title.trim() === "" ? TEMPLATE_COPY.titleRequired : undefined;
}

export function sectionError(form: ReportTemplate): string | undefined {
  return Object.values(form.sections).some(Boolean) ? undefined : TEMPLATE_COPY.sectionRequired;
}

/** 'YYYY-MM-DD'에서 몇 달 전. 그달에 없는 날이면 그달 마지막 날 (서버 LocalDate.minusMonths와 같게) */
export function minusMonths(date: string, months: number): string {
  const [y, m, d] = date.split("-").map(Number);
  const total = y * 12 + (m - 1) - months;
  const year = Math.floor(total / 12);
  const month = total - year * 12 + 1;
  const last = new Date(Date.UTC(year, month, 0)).getUTCDate();
  return `${year}-${String(month).padStart(2, "0")}-${String(Math.min(d, last)).padStart(2, "0")}`;
}

/**
 * 미리보기용 예시 아이 (FR-ADM-009 '오른쪽 A4 미리보기'). 이름 · 품종 · 생년월일 · 예정일 · 미용 1줄 · 병원은 API 설계 3-9 응답 예시 값이다.
 * 보호자 이름, 털 유형, 지난 이력 기간 차이를 보이려고 더한 지난 접종 2줄, 연락 줄 내용은 가짜 예시 값이다 (실제 개인정보 아님).
 * 병원 이름 · 전화번호는 '문자 문구' 탭 값을 읽을 API(#180)가 아직 없어 예시 값이다.
 */
export const PREVIEW_SAMPLE = {
  petName: "보리",
  hospital: { name: "우리동물병원", phone: "0000000000" },
  guardianName: "김다다",
  issuedOn: "2026-11-24",
  petInfo: {
    name: "보리",
    breedName: "말티즈",
    birthDate: "2023-05-02",
    birthDateEstimated: false,
    coatTypeName: "장모",
    groomIntervalDays: null,
  },
  nextSchedules: [{ serviceType: "VACCINE", vaccineTypeName: "종합백신", dueDate: "2026-11-14", missed: false }],
  history: [
    { date: "2026-10-17", serviceType: "GROOMING", summary: "미용" },
    { date: "2025-11-10", serviceType: "VACCINE", summary: "종합백신" },
    { date: "2024-06-01", serviceType: "VACCINE", summary: "광견병" },
  ],
  contactSummary: [{ date: "2026-11-20", summary: "종합백신 · 전화 · 본인 · 전화 안 받음" }],
} satisfies Omit<ReportResponse, "title" | "sections" | "footerNote"> & {
  petName: string;
  petInfo: NonNullable<ReportResponse["sections"]["petInfo"]>;
  nextSchedules: NonNullable<ReportResponse["sections"]["nextSchedules"]>;
  history: NonNullable<ReportResponse["sections"]["history"]>;
  contactSummary: NonNullable<ReportResponse["sections"]["contactSummary"]>;
};

/** 고른 양식대로 예시 리포트를 만든다. 서버(ReportAssembler)처럼 끈 항목은 null, 지난 이력은 기간 안만 */
export function previewReport(form: ReportTemplate): ReportResponse {
  const s = PREVIEW_SAMPLE;
  const from = form.historyMonths === null ? null : minusMonths(s.issuedOn, form.historyMonths);
  const footer = form.footerNote?.trim() ?? "";
  return {
    title: form.title.split(PET_NAME_PLACEHOLDER).join(s.petName),
    hospital: s.hospital,
    guardianName: s.guardianName,
    issuedOn: s.issuedOn,
    sections: {
      petInfo: form.sections.petInfo ? s.petInfo : null,
      nextSchedules: form.sections.nextSchedules ? s.nextSchedules : null,
      history: form.sections.history ? s.history.filter((h) => from === null || h.date >= from) : null,
      contactSummary: form.sections.contactSummary ? s.contactSummary : null,
    },
    footerNote: footer === "" ? null : footer,
  };
}
