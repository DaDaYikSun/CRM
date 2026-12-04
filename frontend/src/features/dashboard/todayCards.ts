// S-02 오늘 할 일 카드 3개 (FR-DASH-001, 화면 설계 SCR-S02-02 ①).
// 숫자는 #152 summary 값 그대로 쓴다. 화면에서 다시 세지 않는다 (K17). 숫자는 모두 아이 수 (POL-MISS-009).
import type { TargetSummary, TargetTab } from "@/lib/api/target";

export interface TodayCard {
  tab: TargetTab;
  label: string;
  value: string;
  linkLabel: string;
  /** 처리한 비율 0~1. 카드 진행 막대 모양에만 쓴다 (디자인 캔버스, #394). 누락 카드는 막대가 없다 */
  progress: number | null;
  /** 숫자 아래 한 줄. 이번 주 카드의 집 단위 진행 (FR-DASH-009, #446, 정책 4-4 [제안]) */
  note: string | null;
}

/** 카드 순서와 이름 (로딩 중에도 이름은 보인다) */
export const CARD_LABEL: Record<TargetTab, string> = { today: "오늘 연락 대상", week: "이번 주(월~일)", missed: "누락" };
export const TODAY_CARD_TABS = Object.keys(CARD_LABEL) as TargetTab[];

/** 화면에 보인 '처리 / 대상' 숫자로 막대 길이만 낸다. 대상이 0이면 빈 막대 */
export function doneRatio(p: { total: number; done: number }): number {
  return p.total === 0 ? 0 : Math.min(1, p.done / p.total);
}

/** 대상이 0이어도 숫자로 보인다 ('0마리 중 0마리 완료', #156 결정 · #592 문구) */
export function todayCards(s: TargetSummary): TodayCard[] {
  return [
    {
      tab: "today",
      label: CARD_LABEL.today,
      value: `${s.today.total}마리 중 ${s.today.done}마리 완료`,
      linkLabel: "오늘 탭 열기",
      progress: doneRatio(s.today),
      note: null,
    },
    {
      tab: "week",
      label: CARD_LABEL.week,
      value: `${s.week.total}마리 중 ${s.week.done}마리 완료`,
      linkLabel: "이번 주 탭 열기",
      progress: doneRatio(s.week),
      note: `이번 주 대상 ${s.weekHouseholds.total}집 중 ${s.weekHouseholds.done}집 완료`,
    },
    { tab: "missed", label: CARD_LABEL.missed, value: `${s.missed}마리`, linkLabel: "누락 탭 열기", progress: null, note: null },
  ];
}

/** 카드를 누르면 연락 대상 목록의 그 탭 (SCR-S02-07) */
export function targetsHref(tab: TargetTab): string {
  return `/targets?tab=${tab}`;
}
