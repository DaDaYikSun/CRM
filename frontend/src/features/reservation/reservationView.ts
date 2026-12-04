// 예약 탭 시간표 규칙 (#433, FR-RSV-002, POL-RSV-005 · 009 · 015). 화면 그리기와 떼어 테스트한다. 날짜는 한국 날짜 'YYYY-MM-DD'.
import type { ReservationLine, ReservationStatus } from "@/lib/api/reservation";
import { addDays } from "@/lib/utils/date";

/** 정책 POL-RSV-009 상태 이름 */
export const STATUS_LABEL: Record<ReservationStatus, string> = {
  BOOKED: "예약됨",
  VISITED: "방문함",
  CANCELED: "취소",
  CANCELED_SAME_DAY: "당일 취소",
  NO_SHOW: "노쇼",
};

/** 정책 POL-RSV-010 '확인 필요' */
export const NEEDS_CHECK_LABEL = "확인 필요";

export type ServiceFilter = "ALL" | "VACCINE" | "GROOMING";

/** 그 날짜가 든 주의 월요일 ~ 일요일 (이번 주(월~일) 판단과 같게, CLAUDE.md 7번) */
export function weekOf(date: string): { start: string; end: string } {
  const [y, m, d] = date.split("-").map(Number);
  const weekday = new Date(Date.UTC(y, m - 1, d)).getUTCDay(); // 0 = 일요일
  const start = addDays(date, weekday === 0 ? -6 : 1 - weekday);
  return { start, end: addDays(start, 6) };
}

/** 주의 7일 (월 ~ 일) */
export function weekDays(date: string): string[] {
  const { start } = weekOf(date);
  return Array.from({ length: 7 }, (_, i) => addDays(start, i));
}

/** 예약 블록 이름: '체리 · 종합백신, 심장사상충' / '콩이 · 미용' (POL-RSV-015) */
export function blockLabel(r: ReservationLine): string {
  const service = r.serviceType === "VACCINE" ? r.vaccineTypes.map((v) => v.name).join(", ") : "미용";
  return `${r.petName} · ${service}`;
}

/** 날짜별 · 시작 시각 순 (서버도 이 순서로 준다) */
export function byDay(lines: ReservationLine[]): Map<string, ReservationLine[]> {
  const map = new Map<string, ReservationLine[]>();
  for (const r of [...lines].sort((a, b) => (a.reservedOn + a.startTime).localeCompare(b.reservedOn + b.startTime))) {
    map.set(r.reservedOn, [...(map.get(r.reservedOn) ?? []), r]);
  }
  return map;
}

/** 'M/D (요일)' */
export function dayLabel(date: string): string {
  const [y, m, d] = date.split("-").map(Number);
  const weekday = "일월화수목금토"[new Date(Date.UTC(y, m - 1, d)).getUTCDay()];
  return `${m}/${d} (${weekday})`;
}

/** 'HH:mm' → 하루 시작부터 분 */
function minutesOf(hhmm: string): number {
  const [h, m] = hhmm.split(":").map(Number);
  return h * 60 + m;
}

/** 시간 격자 한 칸의 예약 자리 (#604). lane: 왼쪽부터 몇 번째 줄(0부터), lanes: 그 겹침 묶음의 줄 수 */
export interface PlacedLine {
  line: ReservationLine;
  /** 격자 맨 위(range.start)부터 분 */
  top: number;
  /** 걸리는 분 (끝 - 시작, 최소 1분) */
  height: number;
  lane: number;
  lanes: number;
  /** 시간이 겹치는 묶음 번호 (그날 안에서 0부터). 2건 이상 묶음은 화면이 '외 N건'으로 접는다 (#604) */
  group: number;
}

/**
 * 하루 예약을 시간 격자에 놓는다 (#604). 시간이 겹치는 예약끼리 한 묶음으로 보고, 묶음 안에서 앞 줄부터 빈 줄에 넣는다.
 * 같은 묶음은 모두 같은 줄 수(lanes)로 나눠 폭이 같다. 끝 시각 = 다음 시작 시각이면 겹치지 않는다.
 */
export function placeDay(lines: ReservationLine[], rangeStart: number): PlacedLine[] {
  const sorted = [...lines].sort((a, b) => minutesOf(a.startTime) - minutesOf(b.startTime) || minutesOf(b.endTime) - minutesOf(a.endTime));
  const placed: PlacedLine[] = [];
  let group: PlacedLine[] = [];
  let laneEnds: number[] = []; // 줄마다 마지막 예약의 끝 분
  let groupEnd = -1;
  let groupNo = 0;
  const close = () => {
    for (const p of group) p.lanes = laneEnds.length;
    placed.push(...group);
    group = [];
    groupNo++;
    laneEnds = [];
  };
  for (const line of sorted) {
    const start = minutesOf(line.startTime);
    const end = Math.max(minutesOf(line.endTime), start + 1);
    if (start >= groupEnd && group.length) close();
    let lane = laneEnds.findIndex((e) => e <= start);
    if (lane < 0) lane = laneEnds.push(end) - 1;
    else laneEnds[lane] = end;
    group.push({ line, top: start - rangeStart, height: end - start, lane, lanes: 0, group: groupNo });
    groupEnd = Math.max(groupEnd, end);
  }
  if (group.length) close();
  return placed;
}

/** 격자 세로 범위(분): 영업시간에 그 밖에 잡힌 예약까지 넣고 정시로 넓힌다 (#604, 영업시간 밖 예약도 보인다 POL-RSV-023) */
export function gridRange(openTime: string, closeTime: string, lines: ReservationLine[]): { start: number; end: number } {
  let start = minutesOf(openTime);
  let end = minutesOf(closeTime);
  for (const l of lines) {
    start = Math.min(start, minutesOf(l.startTime));
    end = Math.max(end, minutesOf(l.endTime));
  }
  return { start: Math.floor(start / 60) * 60, end: Math.ceil(end / 60) * 60 };
}

/** placeDay 결과를 겹침 묶음별로 (그날 시간순, 묶음 안은 시작 · 긴 것 먼저). 맨 앞이 대표 카드, 나머지는 '외 N건' (#604) */
export function groupsOf(placed: PlacedLine[]): PlacedLine[][] {
  const groups: PlacedLine[][] = [];
  for (const p of placed) (groups[p.group] ??= []).push(p);
  return groups;
}
