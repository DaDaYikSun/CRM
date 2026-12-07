// S-06 보호자 상세 · S-07 프로필 수정의 문구와 입력 규칙 (FR-CUS-008). 문구는 정책 정의서 4-2 · 4-4 그대로다.

import { formatDueDate } from "@/features/admin/message-templates/messageTemplateForm";
import type { GuardianDetailPet, GuardianPatch, GuardianTagCode, ResponsePattern } from "@/lib/api/customer";
import { normalizePhone } from "@/lib/utils/phone";

export const GUARDIAN_COPY = {
  subtitle: "연락처와 주의 태그, 같은 집 아이를 관리합니다. 전체 번호는 이 화면과 연락 패널에서만 보입니다.",
  phoneChangeNote: "번호를 바꾸면 번호 확인 날짜가 오늘로 바뀝니다.",
  noContactNote: "'연락 원치 않음'이 붙어 있으면 이 보호자는 연락 대상 목록에 나오지 않습니다.",
  rainbowAdminOnly: "되돌리기는 관리자만 할 수 있습니다.",
  petProfileNote: "아이 프로필을 바꾸면 예정일을 다시 계산합니다",
} as const;

export const GUARDIAN_SAVED_TOAST = "보호자 정보를 저장했습니다.";
export const PET_SAVED_TOAST = "아이 정보를 저장했습니다. 바뀐 항목에 따라 예정일을 다시 계산했습니다.";
export const REVERTED_TOAST = "무지개다리 표시를 되돌렸습니다.";
export const FORBIDDEN_MESSAGE = "이 작업을 할 권한이 없습니다. 필요하면 관리자에게 문의해 주세요.";

/** 정책 4-2 '무지개다리 되돌리기' */
export function revertConfirmMessage(petName: string): string {
  return `${petName}의 무지개다리 표시를 되돌리면 연락 대상과 통계에 다시 들어가고, 이 아이 때문에 생긴 같은 집 연락 보류가 풀립니다.`;
}

/** 정책 4장 '연락 보류' */
export function holdLabel(until: string): string {
  return `${until}까지 연락 보류`;
}

export const TAG_ORDER: GuardianTagCode[] = ["NO_CONTACT", "SMS_ONLY", "SENSITIVE", "CONTACT_TIME"];

export const TAG_LABELS: Record<GuardianTagCode, string> = {
  NO_CONTACT: "연락 원치 않음",
  SMS_ONLY: "문자만",
  SENSITIVE: "예민함",
  CONTACT_TIME: "연락 선호 시간",
};

/** '연락 선호 시간' 메모 상한 (DB contact_time_note VARCHAR(50), FR-CUS-008) */
export const CONTACT_TIME_NOTE_MAX = 50;

export function toggleTag(tags: GuardianTagCode[], tag: GuardianTagCode): GuardianTagCode[] {
  const next = tags.includes(tag) ? tags.filter((t) => t !== tag) : [...tags, tag];
  return TAG_ORDER.filter((t) => next.includes(t));
}

export interface GuardianFormState {
  name: string;
  phone: string;
  subPhone: string;
  preferredContact: "PHONE" | "SMS" | "";
  tags: GuardianTagCode[];
  contactTimeNote: string;
}

/**
 * 수정을 연 뒤 서버 값(current)이 바뀌었을 수 있다. 사용자가 고친 칸(original과 다른 칸)만 form 값을 쓰고,
 * 건드리지 않은 칸은 최신 서버 값을 그대로 둬 옛 값이 되돌아 저장되지 않게 한다. 같은 칸을 둘 다 고쳤으면 사용자 값이 이긴다.
 * sent: 앞선 저장 요청에 담아 보낸 칸. 응답을 잃은 뒤 그 칸을 원래 값으로 되돌려 입력해도 고친 칸으로 본다.
 * 연락 선호 시간 메모는 CONTACT_TIME 태그가 있어야 저장되니, 사용자가 메모를 고쳤는데 그 사이 태그가 지워졌으면 태그를 다시 켠다.
 */
export function applyEdits(
  current: GuardianFormState,
  original: GuardianFormState,
  form: GuardianFormState,
  sent: readonly (keyof GuardianFormState)[] = [],
): GuardianFormState {
  const merged = { ...current } as Record<keyof GuardianFormState, unknown>;
  const edited = (Object.keys(form) as (keyof GuardianFormState)[]).filter(
    (key) => sent.includes(key) || JSON.stringify(form[key]) !== JSON.stringify(original[key]),
  );
  for (const key of edited) merged[key] = form[key];
  const result = merged as unknown as GuardianFormState;
  if (edited.includes("contactTimeNote") && form.tags.includes("CONTACT_TIME") && !result.tags.includes("CONTACT_TIME")) {
    result.tags = toggleTag(result.tags, "CONTACT_TIME");
  }
  return result;
}

/** 저장된 값과 다른 칸만 담는다. 바뀐 것이 없으면 null (저장 요청을 보내지 않는다) */
export function buildGuardianPatch(
  saved: GuardianFormState,
  form: GuardianFormState,
): GuardianPatch | null {
  const patch: GuardianPatch = {};
  if (form.name.trim() !== saved.name) patch.name = form.name.trim();
  if (normalizePhone(form.phone) !== normalizePhone(saved.phone)) patch.phone = normalizePhone(form.phone);
  if (normalizePhone(form.subPhone) !== normalizePhone(saved.subPhone)) {
    patch.subPhone = normalizePhone(form.subPhone) || null;
  }
  if (form.preferredContact !== saved.preferredContact) patch.preferredContact = form.preferredContact || null;
  if (form.tags.join() !== saved.tags.join()) patch.tags = form.tags;
  const note = form.tags.includes("CONTACT_TIME") ? form.contactTimeNote.trim() : "";
  const savedNote = saved.tags.includes("CONTACT_TIME") ? saved.contactTimeNote : "";
  if (note !== savedNote) patch.contactTimeNote = note || null;
  return Object.keys(patch).length > 0 ? patch : null;
}

/** 저장 전 화면 검사. 서버도 같은 검사를 한다 (NFR-SEC-002 · POL-REG-001) */
export function guardianFormErrors(form: GuardianFormState): Partial<Record<"name" | "phone" | "subPhone", string>> {
  const errors: Partial<Record<"name" | "phone" | "subPhone", string>> = {};
  if (!form.name.trim()) errors.name = "보호자 이름을(를) 입력해 주세요.";
  if (!/^\d{9,11}$/.test(normalizePhone(form.phone))) errors.phone = "입력한 값을 확인해 주세요.";
  const sub = normalizePhone(form.subPhone);
  if (sub && !/^\d{9,11}$/.test(sub)) errors.subPhone = "입력한 값을 확인해 주세요.";
  return errors;
}

/** 체중 칸 → 숫자. 비어 있으면 undefined(그대로), 0 이하 · 소수 둘째 자리 이상 · 999.9 초과는 null(오류) */
export function parseWeight(input: string): number | undefined | null {
  const text = input.trim();
  if (!text) return undefined;
  if (!/^\d{1,3}(\.\d)?$/.test(text)) return null;
  const value = Number(text);
  return value > 0 ? value : null;
}

// ---- 아이 선택 항목: 등록번호 · 펫보험 · 사진 (#169, FR-CUS-004) ----

/** DB registration_no VARCHAR(20) */
export const REGISTRATION_NO_MAX = 20;

/** 사진으로 받는 형식: JPG · PNG (POL-REG-007). 서버도 확장자 · 형식 · 내용을 본다 */
export const PHOTO_ACCEPT = "image/jpeg,image/png";
/** POL-REG-007 고정값 50MB (#405). 서버도 같은 값으로 막는다 (PetPhotoService) */
export const PHOTO_MAX_BYTES = 50 * 1024 * 1024;
/** 정책 4-2 '사진 형식 오류 (S-07)' (#405) */
export const PHOTO_FORMAT_MESSAGE = "JPG 또는 PNG 사진만 올릴 수 있습니다.";
/** 정책 4-2 '사진 용량 초과 (S-07)' (#405) */
export const PHOTO_SIZE_MESSAGE = "사진은 50MB까지 올릴 수 있습니다.";
/** 정책 4-2 '사진 올리기 실패 (프로필은 저장했을 때, S-07)'. 네트워크 · 서버 오류일 때만 (#347) */
export const PHOTO_UPLOAD_FAILED = "아이 정보는 저장했습니다. 사진은 올리지 못했습니다. 사진을 다시 골라 저장해 주세요.";
/** 사진 바꾸기 · 지우기 (FR-CUS-012, #333, 정책 4-4 S-07 [제안]) */
export const PHOTO_COPY = {
  replaceHint: "새 사진을 고르고 저장하면 지금 사진이 바뀝니다.",
  deleteLabel: "사진 지우기",
  deleteHint: "저장하면 사진 파일도 지웁니다. 되돌릴 수 없습니다.",
} as const;

/**
 * 올리기 전에 화면이 먼저 막는다 (#322 · #405): 받을 수 없으면 사진 칸 아래에 보일 이유별 문구, 괜찮으면 null.
 * 한 변 8000px · 깨진 파일은 서버가 보고 자기 문구로 답한다 (정책 4-2)
 */
export function photoProblem(file: { type: string; size: number }): string | null {
  if (!PHOTO_ACCEPT.split(",").includes(file.type)) return PHOTO_FORMAT_MESSAGE;
  if (file.size > PHOTO_MAX_BYTES) return PHOTO_SIZE_MESSAGE;
  return null;
}

/**
 * 응답을 잃은 프로필 저장이 서버에 들어갔는지: 다시 읽은 값이 보낸 칸과 모두 같고, 하나는 저장 전과 달라야 한다.
 * 들어갔으면 뒤의 사진 실패에 '사진 올리기 실패' 문구를 쓴다 (정책 4-2, #322)
 */
export function patchLanded<T extends object>(before: T, patch: Partial<T>, after: T): boolean {
  const keys = Object.keys(patch) as (keyof T)[];
  return keys.every((k) => after[k] === patch[k]) && keys.some((k) => before[k] !== patch[k]);
}

/** 펫보험 칸. Select의 빈 값("")이 모름(null, DB 설계 4-3) */
export const INSURANCE_UNKNOWN_LABEL = "모름";
export const INSURANCE_OPTIONS = [
  { value: "true", label: "가입" },
  { value: "false", label: "미가입" },
];

export function insuranceLabel(value: boolean | null): string {
  if (value === null) return INSURANCE_UNKNOWN_LABEL;
  return value ? "가입" : "미가입";
}

export function insuranceToSelect(value: boolean | null): string {
  return value === null ? "" : String(value);
}

export function insuranceFromSelect(value: string): boolean | null {
  return value === "" ? null : value === "true";
}

/** 등록번호 칸 → 보낼 값. 앞뒤 공백을 떼고 비면 null(비움). 저장된 값과 같으면 undefined(보내지 않음) */
export function registrationNoChange(saved: string | null, input: string): string | null | undefined {
  const next = input.trim() || null;
  return next === saved ? undefined : next;
}

/** 정책 4-4 S-06 '응답 패턴' [제안, #445]의 아래 안내 */
export const RESPONSE_PATTERN_NOTE = "문자 연락과 번호 오류만 난 연락은 세지 않습니다. 참고용이며 연락을 막는 기준이 아닙니다.";

/** 정책 4-4 S-06 '응답 패턴': 서버가 센 전화 연락이 3번 이상일 때만 값을 준다 (정책 2-5 [제안]) */
export function responsePatternText(p: ResponsePattern | null): string | null {
  return p ? `전화 ${p.called}번 중 ${p.answered}번 받음` : null;
}

/** 정책 4-4 S-06 '같은 집 다음 예정' [제안]: '체리 접종 12월 5일 · 똘이 미용 12월 9일'. 무지개다리 · 열린 예정이 없는 아이는 뺀다 */
export function householdNextLine(pets: GuardianDetailPet[], today: string): string | null {
  const parts = pets
    .filter((p) => p.status === "ACTIVE" && p.nextSchedule)
    .map((p) => `${p.name} ${p.nextSchedule!.serviceType === "VACCINE" ? "접종" : "미용"} ${formatDueDate(p.nextSchedule!.dueDate, today)}`);
  return parts.length ? parts.join(" · ") : null;
}
