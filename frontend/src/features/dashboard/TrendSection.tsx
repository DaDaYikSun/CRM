import type { Trends } from "@/lib/api/dashboard";
import { METRICS_COPY } from "./metrics";
import {
  BUCKETS,
  TREND_SERIES,
  axisLabelIndexes,
  linePath,
  pointName,
  seriesRates,
  weekLabel,
  xOf,
  yOf,
  type Box,
} from "./trendChart";
import styles from "./dashboard.module.css";

// S-02 재방문율 추이 · 예정일 대비 실제 방문 분포의 그림 부분 (FR-DASH-007 · 008, #185). 불러오기 · 빈 상태는 MetricsSection이 한다.
// 추이는 한 주(월~일) 단위, 대상이 없는 주는 선을 끊는다. 목표선은 넣지 않는다 (FR-DASH-007, #397). 그래프는 SVG로 직접 (#185 결정).
// 카드 모양은 팀 캔버스 S-02 (#399): 추이는 큰 카드 위쪽, 분포는 가운데 카드 막대 4개(누락만 붉은색).

const LINE: Box = { width: 640, height: 220, pad: 28 };
const BAR = { width: 360, height: 180, top: 22 };

/** 막대 색: 예정일 전 · 0~7일 · 8일 이상은 보라 계열, 누락만 붉은색 (캔버스 S-02, #399) */
const BUCKET_COLOR: Record<(typeof BUCKETS)[number]["key"], string> = {
  early: "var(--peri-400)",
  late0to7: "var(--action-primary)",
  late8plus: "var(--peri-300)",
  missed: "var(--bar-missed)",
};

function pct(rate: number | null): string {
  return rate === null ? METRICS_COPY.empty : `${Math.round(rate * 1000) / 10}%`;
}

/** 큰 카드 위쪽: 범례 + 꺾은선. 같은 값은 숨긴 표로 화면 읽기 프로그램에 준다 (PR #257 리뷰) */
export function TrendChart({ data }: { data: Trends }) {
  const weeks = data.weeks;
  return (
    <>
      <ul className={styles.legend}>
        {TREND_SERIES.map((s) => (
          <li key={s.key}>
            <span
              className={`${styles.lineSwatch} ${"dashed" in s && s.dashed ? styles.lineSwatchDashed : ""}`}
              style={{ color: s.color }}
              aria-hidden="true"
            />
            {s.label}
          </li>
        ))}
      </ul>
      <svg className={styles.chart} viewBox={`0 0 ${LINE.width} ${LINE.height}`} aria-hidden="true">
        {[0, 0.5, 1].map((r) => (
          <g key={r}>
            <line x1={LINE.pad} x2={LINE.width - LINE.pad} y1={yOf(r, LINE)} y2={yOf(r, LINE)} className={`${styles.gridLine} ${r > 0 ? styles.gridLineDashed : ""}`} />
            <text x={4} y={yOf(r, LINE) + 4} className={styles.axisText}>
              {r * 100}%
            </text>
          </g>
        ))}
        {axisLabelIndexes(weeks.length).map((i) => (
          <text key={weeks[i].weekStart} x={xOf(i, weeks.length, LINE)} y={LINE.height - 6} textAnchor="middle" className={styles.axisText}>
            {weekLabel(pointName(weeks, i, data.from))}
          </text>
        ))}
        {TREND_SERIES.map((s) => {
          const rates = seriesRates(weeks, s.key);
          return (
            <g key={s.key}>
              <path d={linePath(rates, LINE)} fill="none" stroke={s.color} strokeWidth={2.5} strokeLinecap="round" strokeLinejoin="round"
                strokeDasharray={"dashed" in s && s.dashed ? "5 4" : undefined} />
              {rates.map((rate, i) =>
                rate === null ? null : (
                  <circle key={i} cx={xOf(i, weeks.length, LINE)} cy={yOf(rate, LINE)} r={3} fill={s.color}>
                    <title>{`${pointName(weeks, i, data.from)} 주 ${s.label} ${pct(rate)}`}</title>
                  </circle>
                ),
              )}
            </g>
          );
        })}
      </svg>
      <div className={styles.visuallyHidden}>
      <table>
        <caption>주별 재방문율 추이</caption>
        <thead>
          <tr>
            <th scope="col">주 시작일</th>
            {TREND_SERIES.map((s) => (
              <th key={s.key} scope="col">
                {s.label}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {weeks.map((w, i) => (
            <tr key={w.weekStart}>
              <th scope="row">{pointName(weeks, i, data.from)}</th>
              {TREND_SERIES.map((s) => (
                <td key={s.key}>{pct(w[s.key].rate)}</td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
      </div>
    </>
  );
}

/**
 * 가운데 카드: 막대 4개. 막대는 접종 · 미용 주기 수를 더한 값이다(캔버스는 칸마다 막대 하나, #399).
 * 서비스별 수는 숨긴 표로 남겨 화면 읽기 · 손계산 대조에 쓴다 (FR-DASH-008, 주기 단위).
 */
export function DistributionBars({ data }: { data: Trends }) {
  const { vaccine, grooming } = data.distribution;
  const totals = BUCKETS.map((b) => vaccine[b.key] + grooming[b.key]);
  const max = Math.max(1, ...totals);
  const slot = BAR.width / BUCKETS.length;
  const barWidth = Math.min(48, slot * 0.6);
  return (
    <>
      {/* 칸 이름은 그림 밖 글자로 둔다: 카드 폭이 바뀌어도 이름끼리 겹치지 않고 줄을 바꾼다 */}
      <div className={styles.barChart} aria-hidden="true">
      <svg className={styles.chart} viewBox={`0 0 ${BAR.width} ${BAR.height + 2}`}>
        <line x1={0} x2={BAR.width} y1={BAR.height} y2={BAR.height} className={styles.gridLine} />
        {BUCKETS.map((b, i) => {
          const center = slot * (i + 0.5);
          const h = (totals[i] / max) * (BAR.height - BAR.top);
          return (
            <g key={b.key}>
              <rect x={center - barWidth / 2} y={BAR.height - h} width={barWidth} height={h} fill={BUCKET_COLOR[b.key]} rx={6} />
              <text x={center} y={BAR.height - h - 6} textAnchor="middle" className={styles.barValue}>
                {totals[i]}
              </text>
            </g>
          );
        })}
      </svg>
      <ul className={styles.barLabels}>
        {BUCKETS.map((b) => (
          <li key={b.key}>{b.label}</li>
        ))}
      </ul>
      </div>
      <div className={styles.visuallyHidden}>
      <table>
        <caption>예정일 대비 실제 방문 주기 수</caption>
        <thead>
          <tr>
            <th scope="col">구분</th>
            {BUCKETS.map((b) => (
              <th key={b.key} scope="col">
                {b.label}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {(
            [
              ["접종 (주요 접종)", vaccine],
              ["미용", grooming],
            ] as const
          ).map(([label, buckets]) => (
            <tr key={label}>
              <th scope="row">{label}</th>
              {BUCKETS.map((b) => (
                <td key={b.key}>{buckets[b.key]}</td>
              ))}
            </tr>
          ))}
          <tr>
            <th scope="row">합계</th>
            {totals.map((t, i) => (
              <td key={BUCKETS[i].key}>{t}</td>
            ))}
          </tr>
        </tbody>
      </table>
      </div>
    </>
  );
}
