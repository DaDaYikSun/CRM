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
/** care_note VARCHAR(500) (V9, #413) */
export const CARE_MAX = 500;
/** 안내 줄 수 상한 (서버 ReportTemplateService.CARE_MAX_LINES와 같게, A4 한 장, PR #420 리뷰) */
export const CARE_MAX_LINES = 5;
/** 감기는 줄도 세려고 한 줄을 50자마다 한 줄로 센다 (서버 CARE_LINE_CHARS와 같게, PR #420 리뷰) */
export const CARE_LINE_CHARS = 50;

/** 서버 Java 정규식 \R과 같은 줄바꿈: CRLF, LF, VT, FF, CR, NEL, LS, PS (PR #420 리뷰) */
const LINE_BREAK = /\r\n|[\n\u000B\u000C\r\u0085\u2028\u2029]/;

/** 리포트에 보일 줄 수. 줄마다 50자를 한 줄로 센다 (빈 줄도 한 줄). 서버 ReportTemplateService.careLines와 같은 규칙 */
export function careLines(care: string): number {
  return care
    .split(LINE_BREAK)
    .reduce((sum, line) => sum + Math.max(1, Math.ceil([...line].length / CARE_LINE_CHARS)), 0);
}

/** 글자 수 · 줄 수를 넘으면 정책 4-2 값 형식 오류 문구. 서버도 같은 검사를 한다 */
export function careNoteError(form: ReportTemplate): string | undefined {
  const care = form.careNote?.trim() ?? "";
  // 글자 수는 서버(codePointCount)와 같게 코드 포인트로 센다: 이모지도 한 글자 (PR #420 리뷰)
  const tooLong = [...care].length > CARE_MAX;
  return care !== "" && (tooLong || careLines(care) > CARE_MAX_LINES) ? "입력한 값을 확인해 주세요." : undefined;
}

/** 담을 항목 4가지 이름 (FR-ADM-009 · POL-RPT-001 순서) */
export const SECTION_LABELS: { key: keyof ReportSections; label: string }[] = [
  { key: "petInfo", label: "아이 정보" },
  { key: "nextSchedules", label: "다음 예정일" },
  { key: "history", label: "지난 접종·미용" },
  { key: "contactSummary", label: "병원에서 드린 안내" },
];

/** 정책 4-4 B-05 '진료 · 상담 · 홈케어 안내' 칸 이름. 병원 공통 문구 하나이고 아이별 진료 내용은 담지 않는다 (POL-RPT-002, #413) */
export const CARE_NOTE_LABEL = "진료 · 상담 · 홈케어 안내 (모든 리포트에 같이 담깁니다)";

/** 정책 4-2 '리포트 양식 저장 (B-05)' (#285) */
export const TEMPLATE_SAVED_TOAST = "저장했습니다. 다음에 여는 리포트부터 새 양식을 씁니다.";

/**
 * 지난 이력 기간 선택지: 최근 1년 · 최근 2년 · 전체 셋만 (POL-RPT-001, #285). 서버도 그 밖의 값은 받지 않는다.
 * 'ALL' = 전체(historyMonths null, DB 4-13).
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

export const PERIOD_OPTIONS = PERIODS.map((p) => ({ value: periodValue(p.months), label: p.label }));

/** 서버에 보낼 모양. 제목 · 아래 안내 앞뒤 공백은 서버도 지운다. 빈 아래 안내는 null */
export function toInput(form: ReportTemplate): ReportTemplate {
  return { ...form, title: form.title.trim(), footerNote: blankToNull(form.footerNote), careNote: blankToNull(form.careNote) };
}

/** 앞뒤 공백을 지우고 빈 글자는 null (서버 ReportTemplateService와 같게) */
function blankToNull(text: string | null): string | null {
  const trimmed = text?.trim() ?? "";
  return trimmed === "" ? null : trimmed;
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
 * 병원 이름 · 전화번호는 '문자 문구' 탭 값(GET /api/admin/hospital, #180)을 쓰고, 불러오지 못하면 이 예시 값을 쓴다.
 */
export const PREVIEW_SAMPLE = {
  petName: "보리",
  hospital: { name: "우리동물병원", phone: "01000000000" }, // 예시 번호 010-0000-0000 (CLAUDE.md 8번)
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
} satisfies Omit<ReportResponse, "title" | "sections" | "footerNote" | "careNote"> & {
  petName: string;
  petInfo: NonNullable<ReportResponse["sections"]["petInfo"]>;
  nextSchedules: NonNullable<ReportResponse["sections"]["nextSchedules"]>;
  history: NonNullable<ReportResponse["sections"]["history"]>;
  contactSummary: NonNullable<ReportResponse["sections"]["contactSummary"]>;
};

/** 고른 양식대로 예시 리포트를 만든다. 서버(ReportAssembler)처럼 끈 항목은 null, 지난 이력은 기간 안만 */
export function previewReport(
  form: ReportTemplate,
  hospital: ReportResponse["hospital"] = PREVIEW_SAMPLE.hospital,
): ReportResponse {
  const s = PREVIEW_SAMPLE;
  const from = form.historyMonths === null ? null : minusMonths(s.issuedOn, form.historyMonths);
  return {
    title: form.title.split(PET_NAME_PLACEHOLDER).join(s.petName),
    hospital,
    guardianName: s.guardianName,
    issuedOn: s.issuedOn,
    sections: {
      petInfo: form.sections.petInfo ? s.petInfo : null,
      nextSchedules: form.sections.nextSchedules ? s.nextSchedules : null,
      history: form.sections.history ? s.history.filter((h) => from === null || h.date >= from) : null,
      contactSummary: form.sections.contactSummary ? s.contactSummary : null,
    },
    footerNote: blankToNull(form.footerNote),
    careNote: blankToNull(form.careNote),
  };
}
