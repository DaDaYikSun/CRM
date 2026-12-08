// S-09 방문 기록 모달 규칙 (FR-VIS-001 · 002 · 004, 화면 설계 SCR-S09). 문구는 정책 4-2 · 4-4 그대로.
import type { VisitServiceType } from "@/lib/api/visit";
import { normalizePhone } from "@/lib/utils/phone";
import { charCount } from "@/lib/utils/text";

export const MEMO_MAX = 200; // 서버 VisitService.MEMO_MAX · visit.memo VARCHAR(200)과 같다 (POL-DATA-010)

export const VISIT_COPY = {
  guide: {
    VACCINE: "저장하면 이 접종의 다음 예정일을 규칙 표로 다시 계산합니다.", // 정책 4-4 S-09 접종 저장
    GROOMING: "기록하면 다음 미용 예정일을 다시 계산합니다.", // 정책 4-4 S-09 미용 저장
  },
  memoGuide: "진료 내용·민감한 정보·감정 표현은 적지 않습니다. (200자까지)", // 정책 4-2
  broughtByLabel: "데려온 사람 번호", // 화면 설계 SCR-S09-02 칸 이름 (FR-VIS-004)
  valueCheck: "입력한 값을 확인해 주세요.", // 정책 4-2 입력 값 오류
  // 데려온 사람 번호 빠른 입력 · 칸 안내 (FR-VIS-005, #444, 정책 4-4 S-09 [제안])
  broughtByHint: "주 보호자가 아닌 가족이 데려왔을 때만 적습니다. 보호자 정보는 바뀌지 않습니다.",
  fillSubPhone: "보조 연락처로 채우기",
  fillLastBroughtBy: "지난번 데려온 사람 번호",
} as const;

const SERVICE_LABEL: Record<VisitServiceType, string> = { VACCINE: "접종", GROOMING: "미용" };

/** 정책 4-2 저장 · 완료 안내 "{접종/미용} 기록을 저장했습니다. 다음 예정일을 다시 계산했습니다." */
export function savedMessage(service: VisitServiceType): string {
  return `${SERVICE_LABEL[service]} 기록을 저장했습니다. 다음 예정일을 다시 계산했습니다.`;
}

/**
 * 데려온 사람 번호를 보낼 값으로: 비었으면 null, 아니면 숫자만 (FR-VIS-004, POL-REG-006).
 * 보호자 정보는 바꾸지 않고 그날 방문 기록에만 남는다.
 */
export function broughtByValue(input: string): string | null {
  return input.trim() === "" ? null : normalizePhone(input);
}

/** 비었거나, 하이픈 · 띄어쓰기를 빼면 숫자 9~11자리 (서버 · DB 제약 ck_visit_brought_by와 같다) */
export function isBroughtByValid(input: string): boolean {
  const trimmed = input.trim();
  if (trimmed === "") return true;
  return /^[\d\s-]+$/.test(trimmed) && /^\d{9,11}$/.test(normalizePhone(trimmed));
}

/** 필수가 빠지면 [저장]이 꺼진다 (SCR-S09-03): 접종은 종류, 둘 다 날짜. 오늘 뒤 날짜는 막는다 (#148 결정) */
export function canSave(
  service: VisitServiceType,
  vaccineTypeId: string,
  visitDate: string,
  memo: string,
  today: string,
  broughtBy = "",
): boolean {
  if (service === "VACCINE" && !vaccineTypeId) return false;
  return visitDate !== "" && visitDate <= today && charCount(memo) <= MEMO_MAX && isBroughtByValid(broughtBy);
}

/**
 * 입력한 것이 있어 닫으면 사라지는지 (나가기 경고, FR-COM-003, #243). 처음 연 상태(구분 · 연 날짜 · 빈 칸)와 다르면 true.
 * @param initialService 모달을 연 구분 (미용사는 늘 미용)
 * @param openedDate 모달을 연 날(한국 시간). 연 채로 자정을 넘겨도 비교 기준은 그대로
 */
export function isVisitDirty(
  input: { service: VisitServiceType; vaccineTypeId: string; visitDate: string; memo: string; broughtBy?: string },
  initialService: VisitServiceType,
  openedDate: string,
  openedVaccineTypeId = "",
): boolean {
  return (
    input.service !== initialService ||
    input.vaccineTypeId !== openedVaccineTypeId ||
    input.visitDate !== openedDate ||
    input.memo.trim() !== "" ||
    (input.broughtBy ?? "").trim() !== ""
  );
}
