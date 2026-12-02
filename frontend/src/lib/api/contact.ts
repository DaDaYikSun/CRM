// 연락 패널 · 지난 연락 · 결과 저장 API (C13, API 설계 3-6). 공통 호출 함수만 쓴다.
import type { PageData } from "@/types/common";
import { api } from "./client";
import type { ReservationDraft } from "./reservation";

export type ContactResult = "BOOKED" | "NO_ANSWER" | "REFUSED" | "OTHER_HOSPITAL" | "WRONG_NUMBER";
export type ContactMethod = "PHONE" | "SMS";
export type TalkedWith = "SELF" | "FAMILY";

export interface PanelItem {
  scheduleId: number;
  serviceType: "VACCINE" | "GROOMING";
  vaccineTypeName: string | null;
  dueDate: string; // YYYY-MM-DD
  missed: boolean; // 저장된 누락 판정이 있는지
  noAnswerCount: number; // 1이면 다시 '전화 안 받음'일 때 2일차 확인 창
  nextContactDate: string | null; // 이 날 전에 다시 안 받으면 아직 1일차 (POL-TGT-006, PR #225)
}

export interface ContactPanel {
  guardian: {
    guardianId: number;
    name: string;
    phone: string; // 전체 번호 (이 패널과 보호자 상세에서만, POL-DATA-002)
    subPhone: string | null;
    preferredContact: ContactMethod | null;
    tags: string[];
    contactTimeNote: string | null;
    smsAgreed: boolean;
    phoneStatus: "OK" | "WRONG";
  };
  todayContact: { staffName: string; time: string } | null;
  pets: { petId: number; name: string; items: PanelItem[] }[];
}

/** 타임라인 CONTACT 줄 모양 + petName (API 설계 3-5 · 3-6) */
export interface ContactHistoryItem {
  kind: "CONTACT";
  id: number;
  date: string;
  summary: string; // "전화 · 본인 · 전화 안 받음"
  memo: string | null;
  staffName: string;
  recordedAt: string;
  edited: boolean;
  editable: boolean;
  converted: boolean;
  mockSms: boolean;
  petName: string;
  // S-06 표의 열을 나누려고 summary와 따로 준다 (화면 설계 SCR-S06-02, #223)
  method: ContactMethod;
  talkedWith: TalkedWith | null; // 문자면 없음. 전화여도 남기지 않았으면 없음
  result: ContactResult | null; // 모의 발송만 한 행이면 없음
  itemName: string; // 접종 종류 이름 또는 '미용'
}

export interface SaveContactInput {
  guardianId: number;
  method: ContactMethod;
  talkedWith: TalkedWith | null;
  memo: string | null;
  nextContactDate: string | null;
  items: { scheduleId: number; result: ContactResult }[];
  /** 같은 집 다른 아이의 진행 중 주기에도 같은 결과를 남긴다 (FR-CNT-006, #179). 기본 false (POL-CNT-004) */
  applyToHousehold: boolean;
  /** '예약함'에서 함께 잡는 예약 (#434, 계약 제안 #427). 예약 API(#431) 전에는 보내지 않는다 (RESERVATION_API_READY) */
  reservations?: ReservationDraft[];
}

/** 결과별 후속 처리 (C14, #154). mockSms는 2일차로 끝낸 항목이 없거나 수신 동의가 없으면 null */
export interface SaveContactFollowUp {
  closedScheduleIds: number[];
  mockSms: { sent: boolean; template: "VACCINE" | "GROOMING" } | null;
}

export interface SaveContactResult {
  contactGroupId: string;
  followUp: SaveContactFollowUp;
}

export function getContactPanel(guardianId: number): Promise<ContactPanel> {
  return api.get<ContactPanel>(`/api/guardians/${guardianId}/contact-panel`);
}

export function getContactHistory(guardianId: number, page: number): Promise<PageData<ContactHistoryItem>> {
  return api.get<PageData<ContactHistoryItem>>(`/api/guardians/${guardianId}/contacts?page=${page}`);
}

/** 폼 하나에 키 하나 (K15, frontend/README.md). 저장이 성공하면 다음 저장은 새 키 */
export function saveContact(input: SaveContactInput, idempotencyKey: string): Promise<SaveContactResult> {
  return api.post<SaveContactResult>("/api/contacts", input, { idempotencyKey });
}

/** [문자 보내기] 모의 발송 (#174, API 설계 3-6). sent = false면 기록은 남았고 문자만 못 보냄 (K21) */
export interface SendSmsResult {
  contactGroupId: string;
  body: string;
  template: "VACCINE" | "GROOMING";
  sent: boolean;
}

/** 문구 종류는 서버가 항목으로 정한다 (접종이 있으면 접종, T4) */
export function sendMockSms(
  input: { guardianId: number; items: { scheduleId: number }[] },
  idempotencyKey: string,
): Promise<SendSmsResult> {
  return api.post<SendSmsResult>("/api/contacts/sms", input, { idempotencyKey });
}

/** [문자 보내기] 미리보기 (FR-CNT-007, API 설계 3-6, #180). 서버가 기록할 문구와 같은 문구를 채워 준다. 기록하지 않는다 */
export interface SmsPreview {
  body: string;
  template: "VACCINE" | "GROOMING";
}

export function previewSms(input: { guardianId: number; items: { scheduleId: number }[] }): Promise<SmsPreview> {
  return api.post<SmsPreview>("/api/contacts/sms/preview", input);
}
