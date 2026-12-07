// 전화번호는 숫자만 남겨 저장 · 비교한다 (DB 설계 1장, API 설계 1-4, FR-SRCH-001).

/** 번호 칸 회색 예시 (정책 4-4 '입력칸 예시', #415) */
export const PHONE_PLACEHOLDER = "예) 010-0000-0000";
export const HOSPITAL_PHONE_PLACEHOLDER = "예) 02-000-0000";

/** 하이픈 · 띄어쓰기 등을 지우고 숫자만 남긴다 */
export function normalizePhone(input: string): string {
  return input.replace(/\D/g, "");
}

/** 번호 뒤 4자리 (목록 · 검색 표시용, POL-DATA-002) */
export function phoneLast4(input: string): string {
  return normalizePhone(input).slice(-4);
}

/**
 * 숫자만 저장한 병원 전화번호를 하이픈 형식으로 (정책 4-3 {병원 전화번호} 형식, #227 · POL-RPT-001).
 * 02는 02-000-0000 · 02-0000-0000, 그 밖의 지역번호 · 010은 031-000-0000 · 010-0000-0000, 8자리 대표번호는 1588-0000.
 * 이 규칙에 안 맞는 값은 저장된 그대로 쓴다.
 */
export function formatHospitalPhone(stored: string): string {
  return (
    stored.match(/^(02)(\d{3,4})(\d{4})$/)?.slice(1).join("-") ??
    stored.match(/^(0\d{2})(\d{3,4})(\d{4})$/)?.slice(1).join("-") ??
    stored.match(/^(\d{4})(\d{4})$/)?.slice(1).join("-") ??
    stored
  );
}

/** 보호자 · 병원 번호 표시 (S-04 · S-06 같은 규칙, #636). 02는 02-0000-0000처럼 두 자리로 자른다 */
export const formatPhone = formatHospitalPhone;
