// 연락 대상 API (C11, API 설계 3-6). 공통 호출 함수만 쓴다.
import type { PageData } from "@/types/common";
import { api } from "./client";
import type { ContactResult } from "./contact";

export type TargetTab = "today" | "week" | "missed";

export interface TargetItem {
  scheduleId: number;
  serviceType: "VACCINE" | "GROOMING";
  vaccineTypeName: string | null;
  dueDate: string; // YYYY-MM-DD
  missed: boolean; // 저장된 누락 판정이 있는지
}

export interface TargetPet {
  petId: number;
  name: string;
  items: TargetItem[]; // 가장 가까운 접종 하나 + 미용
  moreItems: TargetItem[]; // 펼치면 보일 나머지 접종
}

/** 한 줄 = 보호자 한 명. 선호 연락 방법 · 주의 태그 · 다음 연락 예정일 · 처리됨 (FR-TGT-004, #173) */
export interface TargetLine {
  guardianId: number;
  guardianName: string;
  phoneLast4: string;
  preferredContact: "PHONE" | "SMS" | null;
  tags: string[]; // NO_CONTACT · SMS_ONLY · SENSITIVE · CONTACT_TIME
  contactTimeNote: string | null;
  nextContactDate: string | null;
  // 줄의 모든 항목에 오늘 결과를 남겼으면 가장 늦은 기록 (POL-TGT-010). result는 문자 모의 발송만 했으면 null
  processedToday: { staffName: string | null; time: string | null; result: ContactResult | null } | null;
  pets: TargetPet[];
}

export interface TargetSummary {
  today: { total: number; done: number };
  week: { total: number; done: number };
  missed: number;
}

export function getTargets(tab: TargetTab, page: number): Promise<PageData<TargetLine>> {
  return api.get<PageData<TargetLine>>(`/api/targets?tab=${tab}&page=${page}`);
}

export function getTargetSummary(): Promise<TargetSummary> {
  return api.get<TargetSummary>("/api/targets/summary");
}
