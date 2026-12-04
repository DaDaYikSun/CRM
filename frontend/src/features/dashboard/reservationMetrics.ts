// S-02 예약 지표 카드 (FR-RSV-007, 정책 2-10 [제안], #438). 숫자는 서버가 센 분자 · 분모에서 바로 낸다 (K17).
import type { ReservationMetrics } from "@/lib/api/dashboard";

export interface ReservationMetricCell {
  label: string;
  value: string | null; // null이면 '-' (분모 0, POL-ERR-008)
  detail: string; // "n / d"
}

/** 세 비율의 합이 100%로 보이게 천분율을 가장 큰 나머지 순으로 맞춘다 (정책 2-10 '세 비율의 합은 100%') */
export function shareTexts(counts: number[]): string[] {
  const total = counts.reduce((a, b) => a + b, 0);
  const exact = counts.map((c) => (c * 1000) / total);
  const base = exact.map(Math.floor);
  let rest = 1000 - base.reduce((a, b) => a + b, 0);
  [...exact.keys()]
    .sort((a, b) => exact[b] - base[b] - (exact[a] - base[a]) || a - b)
    .forEach((i) => {
      if (rest-- > 0) base[i] += 1;
    });
  return base.map((p) => `${p / 10}%`);
}

export function reservationCells(m: ReservationMetrics): ReservationMetricCell[] {
  const rows = [
    { label: "예약 → 방문 전환율", r: m.visitRate },
    { label: "노쇼율", r: m.noShowRate },
    { label: "당일 취소율", r: m.sameDayCancelRate },
  ];
  const denominator = m.visitRate.denominator;
  const texts = denominator ? shareTexts(rows.map((x) => x.r.numerator)) : [];
  return rows.map((x, i) => ({
    label: x.label,
    value: denominator ? texts[i] : null,
    detail: `${x.r.numerator} / ${x.r.denominator}`,
  }));
}
