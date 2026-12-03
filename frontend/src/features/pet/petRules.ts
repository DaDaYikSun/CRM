// S-07 아이 상세의 문구와 표시 규칙 (FR-VIS-003, FR-CUS-003). 문구는 정책 정의서 4-2 · 4-4 · 상태 배지 표 그대로다.
import type { TimelineLine, TimelineType } from "@/lib/api/pet";
import type { Role } from "@/types/common";

export const PET_COPY = {
  active: "재방문 관리 중",
  rainbow: "무지개다리",
  birthEstimated: "생년월일 추정",
  late: "예정 지남",
  missed: "누락",
  converted: "전환",
  timelineEmpty: "아직 기록이 없습니다. 접종이나 미용을 기록하면 여기에 쌓입니다.",
  timelineEmptyFiltered: "이 종류의 기록이 없습니다. 필터를 '전체'로 바꾸면 다른 기록을 볼 수 있습니다.",
  timelineFooter: "20개씩 보여줍니다 · 모든 기록에 기록한 직원과 시간이 자동으로 붙습니다.",
} as const;

/**
 * 아이 상세 프로필 줄 앞에 붙이는 동물 종류 (#414). 강아지는 지금처럼 붙이지 않는다.
 * 고양이는 '고양이', 기타는 '기타(토끼)'. 글자는 정책 4-4 S-08 동물 종류 선택지와 같다
 */
export function speciesPrefix(species: string, speciesOther: string | null): string | null {
  if (species === "CAT") return "고양이";
  if (species === "OTHER") return speciesOther ? `기타(${speciesOther})` : "기타";
  return null;
}

/** 같은 집 아이 탭 이름: 무지개다리면 '(무지개다리)'를 붙인다. 지금 보는 탭 · 형제 탭이 같이 쓴다 (#412) */
export function siblingTabLabel(name: string, status: string): string {
  return status === "RAINBOW" ? `${name} (${PET_COPY.rainbow})` : name;
}

export const FILTERS: { value: TimelineType; label: string }[] = [
  { value: "ALL", label: "전체" },
  { value: "VACCINE", label: "접종" },
  { value: "GROOMING", label: "미용" },
  { value: "CONTACT", label: "연락" },
];

export const KIND_LABEL: Record<TimelineLine["kind"], string> = { VACCINE: "접종", GROOMING: "미용", CONTACT: "연락" };

export type ScheduleBadge = "missed" | "late" | null;

/** 누락은 저장된 판정(missed)만 본다 (K17 ②, T13). '예정 지남'은 누락이 아니고 예정일이 지난 것만 (정책 4-2 상태 배지) */
export function scheduleBadge(missed: boolean, dueDate: string, today: string): ScheduleBadge {
  if (missed) return "missed";
  return dueDate < today ? "late" : null;
}

/** 'YYYY-MM-DDTHH:mm:ss+09:00' → 'HH:mm' (서버가 한국 시간으로 준다, API 설계 1-4) */
export function recordedTime(recordedAt: string): string {
  return recordedAt.slice(11, 16);
}

export function lastPage(total: number, size: number): number {
  return Math.max(1, Math.ceil(total / size));
}

/** 이름 옆에 위험 색으로 보일 주의 태그 (연락을 막는 태그) */
export const SEVERE_TAG = "NO_CONTACT";

/**
 * 번호 확인 배너 문구 (FR-CUS-006, 정책 4-2 '번호 오류 보호자 방문' · '번호 확인', #170).
 * '번호 오류'면 그 문구가 먼저다. 띄울지는 서버가 정한다(phoneCheckNeeded, 마지막 확인 후 1년이 지났거나 번호 오류). 아니면 null
 */
export function phoneBannerMessage(guardian: { phoneStatus: "OK" | "WRONG"; phoneCheckedAt: string; phoneCheckNeeded: boolean }): string | null {
  if (guardian.phoneStatus === "WRONG") return "번호 오류로 표시된 보호자입니다. 새 번호를 확인해 주세요.";
  if (guardian.phoneCheckNeeded) return `번호를 확인해 주세요 (마지막 확인: ${guardian.phoneCheckedAt})`;
  return null;
}

/**
 * S-07 프로필 카드 사진 주소 (FR-CUS-004, #377 · #333 안 B). 미용사는 사진 GET이 403이라 부르지 않는다 (POL-ACC-011).
 * 사진이 없거나 이 주소를 불러오지 못했으면 null (카드는 사진 없이)
 */
export function cardPhotoUrl(photoUrl: string | null, groomer: boolean, failedUrl: string | null): string | null {
  if (groomer || photoUrl === failedUrl) return null;
  return photoUrl;
}

/** 번호 확인 배너를 띄울 역할 (FR-CUS-006). 미용사에게는 없다 (8-1 7번, [확인함]은 서버도 403) */
export function showsPhoneBanner(role: Role): boolean {
  return role !== "GROOMER";
}

/** 같은 집 아이 탭: 지금 아이와 형제를 등록 순(pet_id)으로 한 줄에 (누를 때마다 순서가 바뀌지 않게, QA) */
export function householdTabs<T extends { petId: number }>(current: T, siblings: T[]): T[] {
  return [current, ...siblings.filter((s) => s.petId !== current.petId)].sort((a, b) => a.petId - b.petId);
}

/** 남은 날 막대가 차기 시작하는 날 수: 예정일 30일 전부터 (#443, 요구사항 근거 없음(설계 결정)) */
export const DUE_BAR_DAYS = 30;

/**
 * 접종 진행 한 줄 (FR-CUS-009, #443, 정책 4-4 S-07 [제안]).
 * 기초가 남았으면 '기초 5회 중 2회 ●●○○○', 아니면 '올해 3회'. 진행이 없으면 null
 */
export function progressLabel(p: { primaryTotal: number | null; primaryDone: number | null; thisYear: number } | undefined): string | null {
  if (!p) return null;
  if (p.primaryTotal !== null && p.primaryDone !== null) {
    const dots = "●".repeat(p.primaryDone) + "○".repeat(Math.max(0, p.primaryTotal - p.primaryDone));
    return `기초 ${p.primaryTotal}회 중 ${p.primaryDone}회 ${dots}`;
  }
  return `올해 ${p.thisYear}회`;
}

/**
 * 다음 예정까지 남은 날 (#443). days는 예정일 - 오늘. 막대 fill은 0~1(30일 전부터 차서 예정일에 가득), 지나면 over.
 * 글자는 '{n}일 남음' · '오늘' · '{n}일 지남'
 */
export function dueBar(dueDate: string, today: string): { days: number; fill: number; over: boolean; label: string } {
  const utc = (d: string) => Date.UTC(Number(d.slice(0, 4)), Number(d.slice(5, 7)) - 1, Number(d.slice(8, 10)));
  const days = Math.round((utc(dueDate) - utc(today)) / 86_400_000);
  const fill = Math.min(1, Math.max(0, (DUE_BAR_DAYS - days) / DUE_BAR_DAYS));
  const label = days > 0 ? `${days}일 남음` : days === 0 ? "오늘" : `${-days}일 지남`;
  return { days, fill, over: days < 0, label };
}
