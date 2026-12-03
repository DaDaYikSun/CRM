// 아이 상세 · 통합 타임라인 API (C9, API 설계 3-3 · 3-5). 공통 호출 함수만 쓴다.
import type { PageData } from "@/types/common";
import { api } from "./client";
import type { ContactMethod, ContactResult, TalkedWith } from "./contact";
import type { GuardianTagCode } from "./customer";

export interface PetDetailResponse {
  pet: {
    petId: number;
    name: string;
    species: "DOG" | "CAT" | "OTHER";
    /** 기타일 때 동물 이름 (#414) */
    speciesOther: string | null;
    status: "ACTIVE" | "RAINBOW";
    breed: { id: number; name: string };
    coatType: { id: number; name: string };
    birthDate: string;
    birthDateEstimated: boolean;
    /** 선택 항목 (#169, FR-CUS-004) */
    registrationNo: string | null;
    /** 사진 받는 주소 (GET /api/pets/{id}/photo?v=…, 관리자 · 데스크만). 사진이 없으면 null */
    photoUrl: string | null;
    /** null = 모름 */
    hasPetInsurance: boolean | null;
    weightKg: number | null;
    contactHoldUntil: string | null;
    groomInterval: { days: number; basis: "DEFAULT" | "MEDIAN" } | null;
  };
  /** 전체 번호는 오지 않는다 (NFR-SEC-003) */
  guardian: {
    guardianId: number;
    name: string;
    phoneLast4: string;
    tags: GuardianTagCode[];
    phoneStatus: "OK" | "WRONG";
    phoneCheckedAt: string; // 번호를 마지막으로 확인한 날
    phoneCheckNeeded: boolean; // 번호 확인 배너를 띄울지 (서버가 한국 날짜로 정함, FR-CUS-006, #170)
  };
  siblings: { petId: number; name: string; status: "ACTIVE" | "RAINBOW" }[];
  /** 진행 중(OPEN) 주기만. missed는 저장된 판정 (T13) */
  schedules: {
    scheduleId: number;
    serviceType: "VACCINE" | "GROOMING";
    vaccineType: { vaccineTypeId: number; name: string; isMajor: boolean } | null;
    dueDate: string;
    missed: boolean;
  }[];
  /** 접종 종류별 진행 (FR-CUS-009, #443). primaryTotal · primaryDone은 기초가 남았을 때만, 아니면 null */
  vaccineProgress: { vaccineTypeId: number; primaryTotal: number | null; primaryDone: number | null; thisYear: number }[];
}

export type TimelineType = "ALL" | "VACCINE" | "GROOMING" | "CONTACT";

export interface TimelineLine {
  kind: "VACCINE" | "GROOMING" | "CONTACT";
  id: number;
  date: string;
  summary: string;
  memo: string | null;
  staffName: string;
  recordedAt: string;
  edited: boolean;
  editable: boolean;
  /** 연락 줄만 */
  converted?: boolean;
  mockSms?: boolean;
  /** 방문 줄만: 데려온 사람 번호 (FR-VIS-004). 미용사에게는 뒤 4자리 (POL-ACC-011) */
  broughtByPhone?: string;
  /** 연락 줄만: 기록 수정 창의 처음 값 (#178) */
  method?: ContactMethod;
  talkedWith?: TalkedWith;
  result?: ContactResult;
  nextContactDate?: string;
}

export function fetchPetDetail(petId: number): Promise<PetDetailResponse> {
  return api.get<PetDetailResponse>(`/api/pets/${petId}`);
}

/** type을 빼면 서버가 역할에 맞게 준다 (미용사는 미용 줄만, POL-ACC-011) */
export function fetchPetTimeline(petId: number, page: number, type?: TimelineType): Promise<PageData<TimelineLine>> {
  const query = type ? `type=${type}&page=${page}` : `page=${page}`;
  return api.get<PageData<TimelineLine>>(`/api/pets/${petId}/timeline?${query}`);
}
