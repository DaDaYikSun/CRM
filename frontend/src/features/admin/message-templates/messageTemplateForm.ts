// B-04 문자 문구 · 병원 정보 입력 검사 · 미리보기 (#180, FR-ADM-008, POL-CNT-005, 정책 4-3, 화면 설계 SCR-B04-02 ~ 04).
// 문구는 정책 정의서 4-2 · 4-3 · 4-4 그대로. 서버도 같은 검사를 하고(MessageTemplateService · HospitalInfoService),
// 칸 채우기 규칙은 서버 MessageFormat과 같다 (미리보기 = 실제 문자 모양).
import type { HospitalInfo, MessageTemplateCode } from "@/lib/api/admin";
import { addDays } from "@/lib/utils/date";
import { formatHospitalPhone, normalizePhone } from "@/lib/utils/phone";

export const B04_COPY = {
  /** 4-2 TEMPLATE_PLACEHOLDER_MISSING */
  placeholderMissing: "필수 칸이 빠져 저장하지 못했습니다. 문구에 '{아이 이름}'과 '{예정일}'을 넣어 주세요.",
  /** 4-2 '문자 문구 · 병원 정보 저장 (B-04)' */
  saved: "저장했습니다. 다음 문자부터 새 문구를 씁니다.",
  /** 4-4 B-04 미리보기 아래 */
  previewNote:
    "진료 내용이나 가격은 넣지 않습니다. 21시~다음 날 8시에는 보내기 전에 경고가 뜨고, 실제로 보내지 않고 모의 발송으로 기록합니다. 전화 안 받음 2일차 뒤 보내는 문자도 이 문구를 씁니다.",
  /** 4-2 필수 항목 ("{항목}을(를) 입력해 주세요.") */
  nameRequired: "병원 이름을(를) 입력해 주세요.",
  phoneRequired: "병원 전화번호을(를) 입력해 주세요.",
  /** 4-2 입력 값 오류 (VALIDATION_FAILED 그 밖) */
  invalid: "입력한 값을 확인해 주세요.",
} as const;

/** 칸 넣기 버튼 (SCR-B04-02 순서) */
export const PLACEHOLDERS = ["{병원 이름}", "{아이 이름}", "{접종 종류}", "{예정일}", "{병원 전화번호}"] as const;

/** 문구 2개 이름 (SCR-B04-02 '접종 안내 문자 / 미용 안내 문자'). 순서는 서버 목록 순서와 같다 */
export const TEMPLATE_LABEL: Record<MessageTemplateCode, string> = {
  VACCINE: "접종 안내 문자",
  GROOMING: "미용 안내 문자",
};

/** 컬럼 길이 (DB 4-12 body VARCHAR(1000), DB 4-8 setting_value VARCHAR(100)) */
export const BODY_MAX = 1000;
export const HOSPITAL_VALUE_MAX = 100;

/**
 * 단문(SMS) 최대 바이트 [?] (#180 남은 질문: SMS / LMS를 나누는 글자 수(바이트) 기준은 정책에 없다).
 * [제안] 국내 문자 서비스 관례인 90바이트(한글 2바이트, 영문 · 숫자 · 기호 1바이트)로 둔다. 정책 담당이 정하면 바꾼다.
 */
export const SMS_MAX_BYTES = 90;

/** {아이 이름}과 {예정일}이 모두 있어야 저장할 수 있다 (POL-CNT-005) */
export function placeholderError(body: string): string | undefined {
  return body.includes("{아이 이름}") && body.includes("{예정일}") ? undefined : B04_COPY.placeholderMissing;
}

export function hospitalNameError(name: string): string | undefined {
  return name.trim() === "" ? B04_COPY.nameRequired : undefined;
}

/** 하이픈 · 띄어쓰기는 받고 숫자만 저장한다 (API 설계 1-4, DB 4-8). 그 밖의 글자가 있으면 공통 문구 */
export function hospitalPhoneError(phone: string): string | undefined {
  if (phone.replace(/[-\s]/g, "") === "") return B04_COPY.phoneRequired;
  return /^[\d\s-]+$/.test(phone) ? undefined : B04_COPY.invalid;
}

/** 서버에 보낼 병원 정보 (이름 앞뒤 공백 지움, 번호는 숫자만) */
export function toHospitalInput(h: HospitalInfo): HospitalInfo {
  return { name: h.name.trim(), phone: normalizePhone(h.phone) };
}

/** 문구 칸 위치(선택한 곳)에 칸을 넣는다. 넣은 뒤 커서 자리도 돌려준다 */
export function insertAt(text: string, start: number, end: number, token: string): { text: string; caret: number } {
  return { text: text.slice(0, start) + token + text.slice(end), caret: start + token.length };
}

/** {예정일} 형식: '11월 20일', 올해가 아니면 '2027년 1월 5일', 지났으면 뒤에 '(지남)' (정책 4-3, #227). 날짜는 'YYYY-MM-DD' */
export function formatDueDate(due: string, today: string): string {
  const [y, m, d] = due.split("-").map(Number);
  const date = due.slice(0, 4) === today.slice(0, 4) ? `${m}월 ${d}일` : `${y}년 ${m}월 ${d}일`;
  return due < today ? `${date}(지남)` : date;
}

export interface FillValues {
  hospitalName: string;
  petName: string;
  vaccineTypeName: string | null;
  dueDate: string; // 이미 형식을 맞춘 값
  hospitalPhone: string; // 이미 하이픈을 넣은 값
}

/** 칸을 값으로 채운다. 값 안의 글자는 다시 바꾸지 않는다 (서버 MessageFormat.fill과 같음) */
export function fillTemplate(body: string, v: FillValues): string {
  const values: Record<string, string> = {
    "{병원 이름}": v.hospitalName,
    "{아이 이름}": v.petName,
    "{접종 종류}": v.vaccineTypeName ?? "",
    "{예정일}": v.dueDate,
    "{병원 전화번호}": v.hospitalPhone,
  };
  return body.replace(/\{병원 이름\}|\{아이 이름\}|\{접종 종류\}|\{예정일\}|\{병원 전화번호\}/g, (token) => values[token]);
}

/**
 * 예시 아이 '보리' 미리보기 (FR-ADM-008). 병원 정보는 저장 전 입력 값을 바로 쓴다.
 * 접종 종류 '종합백신'은 API 설계 3-6 미리보기 예시 값, 예정일은 오늘부터 7일 뒤인 예시 값이다 (지나지 않은 날로 보이게).
 */
export function previewMessage(body: string, hospital: HospitalInfo, today: string): string {
  return fillTemplate(body, {
    hospitalName: hospital.name.trim(),
    petName: "보리",
    vaccineTypeName: "종합백신",
    dueDate: formatDueDate(addDays(today, 7), today),
    hospitalPhone: formatHospitalPhone(normalizePhone(hospital.phone)),
  });
}

/** 문자 바이트 수 (한글 등 2바이트, 영문 · 숫자 · 기호 1바이트) */
export function smsBytes(text: string): number {
  let bytes = 0;
  for (const ch of text) bytes += ch.charCodeAt(0) <= 0x7f ? 1 : 2;
  return bytes;
}

/** 글자 수에 따라 단문(SMS) · 장문(LMS) (FR-ADM-008, 정책 4-3) */
export function smsType(text: string): "단문(SMS)" | "장문(LMS)" {
  return smsBytes(text) <= SMS_MAX_BYTES ? "단문(SMS)" : "장문(LMS)";
}
