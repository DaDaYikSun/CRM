// 기록 수정 · 수정 이력 API (C20, API 설계 3-5 · 3-6 · 3-7, FR-COM-004, #178). 공통 호출 함수만 쓴다.
import { api } from "./client";
import type { TalkedWith } from "./contact";

/** 보낸 칸만 고친다. null은 비움 */
export interface VisitEditInput {
  memo?: string | null;
  broughtByPhone?: string | null;
}

/** 보낸 칸만 고친다. 통화한 사람은 전화 기록만, 다음 연락 예정일은 '전화 안 받음' 기록만 */
export interface ContactEditInput {
  memo?: string | null;
  talkedWith?: TalkedWith | null;
  nextContactDate?: string;
}

export type EditTargetType = "VISIT" | "CONTACT_LOG";

/** 수정 한 번: 바뀐 칸만 전 · 후 값 (칸 이름은 위 입력 이름과 같다) */
export interface EditHistoryItem {
  before: Record<string, string | null> | null;
  after: Record<string, string | null>;
  staffName: string;
  changedAt: string; // +09:00
}

/** PATCH /api/visits/{id}. 키는 수정 창 하나에 하나 (K15) */
export function editVisit(visitId: number, input: VisitEditInput, idempotencyKey: string) {
  return api.patch<{ visitId: number; edited: boolean }>(`/api/visits/${visitId}`, input, { idempotencyKey });
}

/** PATCH /api/contacts/{id}. 관리자 · 데스크만 (T3) */
export function editContact(contactLogId: number, input: ContactEditInput, idempotencyKey: string) {
  return api.patch<{ contactLogId: number; edited: boolean }>(`/api/contacts/${contactLogId}`, input, {
    idempotencyKey,
  });
}

/** GET /api/edit-history. 미용사는 미용 방문 기록만 (POL-ACC-011) */
export function fetchEditHistory(targetType: EditTargetType, targetId: number): Promise<EditHistoryItem[]> {
  return api.get<EditHistoryItem[]>(`/api/edit-history?targetType=${targetType}&targetId=${targetId}`);
}
