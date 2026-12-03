// 아이 일정 요약 리포트 API (C19, API 설계 3-9). 공통 호출 함수만 쓴다.
import { api } from "./client";

export interface ReportResponse {
  /** '{아이 이름}'을 서버가 채운 제목 (POL-RPT-001) */
  title: string;
  /** 병원 이름 · 전화번호(숫자만). 문자 문구 탭과 같은 값 (FR-ADM-008) */
  hospital: { name: string; phone: string };
  guardianName: string;
  /** 발행일 (한국 시간) */
  issuedOn: string;
  /** 리포트 양식에서 끈 항목은 null (API 설계 3-9). 진료 내용 칸은 없다 (POL-RPT-002) */
  sections: {
    petInfo: {
      name: string;
      breedName: string;
      birthDate: string;
      birthDateEstimated: boolean;
      coatTypeName: string;
      groomIntervalDays: number | null;
    } | null;
    /** missed는 저장된 누락 판정 (T13) */
    nextSchedules: { serviceType: "VACCINE" | "GROOMING"; vaccineTypeName: string | null; dueDate: string; missed: boolean }[] | null;
    history: { date: string; serviceType: "VACCINE" | "GROOMING"; summary: string }[] | null;
    contactSummary: { date: string; summary: string }[] | null;
  };
  footerNote: string | null;
  /** 병원 공통 진료 · 상담 · 홈케어 안내 (B-05, #413). null이면 그 칸을 그리지 않는다 */
  careNote: string | null;
}

export function fetchReport(petId: number): Promise<ReportResponse> {
  return api.get<ReportResponse>(`/api/reports/${petId}`);
}
