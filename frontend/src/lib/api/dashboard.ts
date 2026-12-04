// 대시보드 지표 API (C15, API 설계 3-8). 공통 호출 함수만 쓴다.
import type { ContactResult } from "./contact";
import type { PageData } from "@/types/common";
import { api } from "./client";

/** 비율 · 분자 · 분모. 분모가 0이면 rate = null (POL-ERR-008) */
export interface Ratio {
  rate: number | null;
  numerator: number;
  denominator: number;
}

export interface Conversion {
  rate: number | null;
  converted: number;
  total: number;
}

export type ContactMethod = "PHONE" | "SMS";

export interface Metrics {
  from: string; // YYYY-MM-DD
  to: string;
  revisitRate: { vaccine: Ratio; grooming: Ratio };
  vaccineMissRate: Ratio;
  /** 예정일 대비 실제 방문 차이(일)의 평균, 서비스별 (#157) */
  avgGapDays: { vaccine: number | null; grooming: number | null };
  conversionByResult: Record<ContactResult, Conversion>;
  conversionByMethod: Record<ContactMethod, Conversion>;
}

/** 기간을 비우면 서버가 이번 달(한국 시간)로 센다 (SCR-S02-03). 기간 선택은 #176 */
export function getMetrics(from?: string, to?: string): Promise<Metrics> {
  const q = new URLSearchParams();
  if (from) q.set("from", from);
  if (to) q.set("to", to);
  const query = q.toString();
  return api.get<Metrics>(`/api/dashboard/metrics${query ? `?${query}` : ""}`);
}

/** ④ 번호 오류 보호자 한 줄 (FR-DASH-004, C22, #170). 칸은 화면 설계 SCR-S02-02 ④ */
export interface WrongNumberLine {
  guardianId: number;
  name: string;
  phoneLast4: string;
  phoneCheckedAt: string; // 번호를 마지막으로 확인한 날
  petNames: string[]; // 무지개다리가 아닌 아이
  wrongMarkedOn: string | null; // 마지막 '번호 오류' 연락을 남긴 날
  wrongMarkedBy: string | null; // 그 연락을 남긴 직원
}

export function getWrongNumbers(page = 1): Promise<PageData<WrongNumberLine>> {
  return api.get<PageData<WrongNumberLine>>(`/api/dashboard/wrong-numbers?page=${page}`);
}

/** 재방문율 추이 한 주 (FR-DASH-007, #185). 대상이 없는 주는 rate = null이라 선을 끊는다 */
export interface TrendWeek {
  weekStart: string; // 월요일 YYYY-MM-DD
  vaccineRevisit: Ratio;
  groomingRevisit: Ratio;
  vaccineMiss: Ratio;
}

/** 예정일 대비 실제 방문 분포, 주기 수 (FR-DASH-008). 누락 판정이 저장된 주기는 missed에만 */
export interface VisitBuckets {
  early: number;
  late0to7: number;
  late8plus: number;
  missed: number;
}

export interface Trends {
  from: string;
  to: string;
  weeks: TrendWeek[];
  distribution: { vaccine: VisitBuckets; grooming: VisitBuckets };
}

/** 기간 규칙은 getMetrics와 같다 (#176) */
export function getTrends(from?: string, to?: string): Promise<Trends> {
  const q = new URLSearchParams();
  if (from) q.set("from", from);
  if (to) q.set("to", to);
  const query = q.toString();
  return api.get<Trends>(`/api/dashboard/trends${query ? `?${query}` : ""}`);
}

/** 고객 그룹별 보호자 수 · 누락 위험 아이 (FR-DASH-006, 정책 2-9, #332). total은 전체, items는 가장 오래 지난 순 앞쪽 일부 */
export interface CustomerGroups {
  groups: { loyal: number; regular: number; dormant: number };
  atRisk: { total: number; items: { petId: number; petName: string; guardianName: string; dueDate: string }[] };
}

export function getCustomerGroups(): Promise<CustomerGroups> {
  return api.get<CustomerGroups>("/api/dashboard/customer-groups");
}

/** 예약 지표 (FR-RSV-007, POL-RSV-013, #438). 분모 = 방문함 + 노쇼 + 당일 취소. 기간 규칙은 getMetrics와 같다 */
export interface ReservationMetrics {
  from: string;
  to: string;
  visitRate: Ratio;
  noShowRate: Ratio;
  sameDayCancelRate: Ratio;
}

export function getReservationMetrics(from?: string, to?: string): Promise<ReservationMetrics> {
  const q = new URLSearchParams();
  if (from) q.set("from", from);
  if (to) q.set("to", to);
  const query = q.toString();
  return api.get<ReservationMetrics>(`/api/dashboard/reservation-metrics${query ? `?${query}` : ""}`);
}
