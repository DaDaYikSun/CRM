"use client";

import { useEffect, useRef, useState, type FormEvent, type ReactNode } from "react";
import { Button } from "@/components/ui/Button";
import { ErrorState } from "@/components/ui/ErrorState";
import { SegmentedControl } from "@/components/ui/SegmentedControl";
import { TextField } from "@/components/ui/TextField";
import { getMetrics, getReservationMetrics, getTrends, type Metrics } from "@/lib/api/dashboard";
import { loadFailure, type Failure } from "@/lib/api/failure";
import { useQueryWithRetry } from "@/lib/hooks/useQueryWithRetry";
import { todayKst } from "@/lib/utils/date";
import { METRICS_COPY, hasContacts, methodRows, resultRows, revisitCards, type ConversionRow } from "./metrics";
import { reservationCells } from "./reservationMetrics";
import { DistributionBars, TrendChart } from "./TrendSection";
import { hasTrendData } from "./trendChart";
import {
  PERIOD_GUIDE,
  PERIOD_OPTIONS,
  customPeriodError,
  msUntilKstMidnight,
  presetPeriod,
  type Period,
  type PeriodError,
  type PeriodKind,
} from "./period";
import styles from "./dashboard.module.css";

// S-02 ② 재방문 지표 · ③ 연락 효과 · 추이 · 분포 (FR-DASH-002 · 003 · 005 · 007 · 008, 화면 설계 SCR-S02-02 · 03, #157 · #176 · #185).
// 기간은 처음 '이번 달'. 이번 달 / 지난 3개월 / 직접 선택으로 바꾸면 페이지 이동 없이 다시 계산한다 (FR-DASH-005, #176).
// 카드 모양은 팀 캔버스 S-02 (#399): 기간 줄 · 큰 카드(추이 위 + 지표 4칸 아래) · 가운데 카드 3개(분포 · 결과별 · 방법별).
// 카드마다 격자 자리 이름(areaPeriod · areaMain · areaDistribution · areaResult · areaMethod)을 붙인다. 페이지 격자는 #398.
const LOADING = METRICS_COPY.loading;

/** "62.1%" → 막대 너비 "62.1%". 막대 길이(모양)에만 쓴다. 숫자는 metrics.ts가 낸 글자 그대로 보인다 */
function barWidth(rate: string): string {
  return `${Math.min(100, Math.max(0, parseFloat(rate) || 0))}%`;
}

/** 흰 카드 하나: 제목 + 내용 */
function Card({ id, title, area, busy, children }: { id: string; title: string; area: string; busy?: boolean; children: ReactNode }) {
  return (
    <section className={`${styles.panel} ${area}`} aria-labelledby={id} aria-busy={busy || undefined}>
      <h2 id={id} className={styles.sectionTitle}>
        {title}
      </h2>
      {children}
    </section>
  );
}

// 결과 유형별: 결과마다 가로 막대 + "82% (37/45)" (캔버스 S-02, #399). 막대는 화면 읽기에서 숨김
function ResultBars({ rows }: { rows: ConversionRow[] }) {
  return (
    <ul className={styles.resultList}>
      {rows.map((r, i) => (
        <li key={r.label} className={styles.resultRow}>
          <span className={styles.resultLabel}>{r.label}</span>
          <span className={styles.barTrack} aria-hidden="true">
            {r.rate !== null && (
              <span className={`${styles.barFill} ${i === 0 ? styles.barFillStrong : ""}`} style={{ width: barWidth(r.rate) }} />
            )}
          </span>
          {r.rate === null ? (
            <span className={`${styles.resultValue} ${styles.resultEmpty}`}>{METRICS_COPY.empty}</span>
          ) : (
            <span className={styles.resultValue}>
              <strong>{r.rate}</strong> ({r.fraction})
            </span>
          )}
        </li>
      ))}
    </ul>
  );
}

// 방법별: 방법마다 큰 숫자 칸 + "N건 중 N건 전환" (캔버스 S-02, #399)
function MethodBoxes({ rows }: { rows: ConversionRow[] }) {
  return (
    <ul className={styles.methodBoxes}>
      {rows.map((r) => (
        <li key={r.label} className={styles.methodBox}>
          <span className={styles.methodLabel}>{r.label}</span>
          <span className={styles.visuallyHidden}>전환율 </span>
          {r.rate === null ? (
            <span className={styles.muted}>{METRICS_COPY.empty}</span>
          ) : (
            <strong className={styles.methodRate}>{r.rate}</strong>
          )}
          <span className={styles.methodCount}>{r.outOf}</span>
        </li>
      ))}
    </ul>
  );
}

export function MetricsSection() {
  // 렌더할 때마다 다시 읽고, 한국 자정 · 화면 복귀 때 다시 그린다: 연 채로 자정을 넘겨도 날짜 칸의 max가 새 날짜를 쓴다 (PR #255 리뷰)
  const today = todayKst();
  const [, redraw] = useState(0);
  useEffect(() => {
    let timer: ReturnType<typeof setTimeout>;
    const tick = () => {
      redraw((n) => n + 1);
      clearTimeout(timer);
      timer = setTimeout(tick, msUntilKstMidnight(Date.now()));
    };
    timer = setTimeout(tick, msUntilKstMidnight(Date.now()));
    window.addEventListener("focus", tick);
    document.addEventListener("visibilitychange", tick);
    return () => {
      clearTimeout(timer);
      window.removeEventListener("focus", tick);
      document.removeEventListener("visibilitychange", tick);
    };
  }, []);
  const [kind, setKind] = useState<PeriodKind>("month");
  const [period, setPeriod] = useState<Period>(() => presetPeriod("month", todayKst()));
  const [draft, setDraft] = useState<Period>(period);
  const [draftError, setDraftError] = useState<PeriodError | null>(null);
  const [metrics, setMetrics] = useState<Metrics | null>(null);
  const [error, setError] = useState<Failure | null>(null);
  const [attempt, setAttempt] = useState(0);
  const heading = useRef<HTMLHeadingElement>(null);
  // 추이 · 분포는 큰 카드와 가운데 카드가 같이 쓴다. 한 번만 부른다 (#185 API)
  // 기간을 바꾼 직후 응답 전에는 이전 기간 숫자를 보이지 않는다: 결과에 기간 키를 붙여 다르면 없는 것으로 본다 (#636)
  const periodKey = `${period.from}|${period.to}`;
  const trends = useQueryWithRetry(
    () => getTrends(period.from, period.to).then((result) => ({ key: periodKey, result })),
    [period.from, period.to],
  );
  const trendData = trends.data?.key === periodKey ? trends.data.result : null;

  // 예약 지표 (#438): 같은 기간으로 센다
  const reservation = useQueryWithRetry(
    () => getReservationMetrics(period.from, period.to).then((result) => ({ key: periodKey, result })),
    [period.from, period.to],
  );
  const reservationData = reservation.data?.key === periodKey ? reservation.data.result : null;

  useEffect(() => {
    let stale = false;
    setMetrics(null);
    setError(null);
    getMetrics(period.from, period.to)
      .then((m) => !stale && setMetrics(m))
      .catch((e: unknown) => {
        if (!stale) setError(loadFailure(e)); // 권한 없음(403)은 서버 문구 그대로 (T11)
      });
    return () => {
      stale = true;
    };
  }, [attempt, period]);

  function choose(next: PeriodKind) {
    setKind(next);
    setDraftError(null);
    if (next === "custom") {
      // 지금 보고 있는 기간에서 고치기 시작한다. 이미 직접 선택이면 고치던 입력을 둔다 (PR #255 리뷰)
      if (kind !== "custom") setDraft(period);
    } else {
      setPeriod(presetPeriod(next, todayKst())); // 누른 순간의 한국 날짜
    }
  }

  function applyCustom(event: FormEvent) {
    event.preventDefault();
    const error = customPeriodError(draft, todayKst());
    setDraftError(error);
    if (!error) setPeriod({ ...draft });
  }

  const retryMetrics = error?.retry
    ? () => {
        heading.current?.focus();
        setAttempt((n) => n + 1);
      }
    : undefined;

  /** 추이 · 분포 칸의 불러오는 중 · 실패 · 빈 상태. 그릴 수 있으면 null (지표 카드보다 늦게 올 수 있어 따로 둔다, PR #257 리뷰) */
  function trendState(placeholder: string): ReactNode {
    if (trends.failure && !trendData) {
      return (
        <ErrorState
          message={trends.failure.message}
          onRetry={trends.failure.retry ? trends.retry : undefined}
          retrying={trends.loading}
        />
      );
    }
    if (!trendData) {
      // #691: 그림과 같은 비율의 자리를 먼저 잡아 그림이 올 때 아래 내용이 밀리지 않게 한다
      return (
        <div className={`${styles.chartPlaceholder} ${placeholder}`}>
          <p className={styles.status} role="status">
            {LOADING}
          </p>
        </div>
      );
    }
    if (!hasTrendData(trendData.weeks, trendData.distribution)) return <p className={styles.empty}>{METRICS_COPY.empty}</p>;
    return null;
  }
  const trendFallback = trendState(styles.linePlaceholder);
  const distributionFallback = trendState(styles.barPlaceholder);
  const metricsLoading = metrics === null && error === null;
  const cardSkeleton = (
    <div aria-hidden="true">
      <span className={styles.skeleton} />
    </div>
  );
  // #691: 스켈레톤 칸이 실제 칸(이름 · 큰 숫자 · 보조 줄)과 같은 줄 높이를 갖게 같은 모양으로 그린다
  const metricCellSkeleton = (i: number) => (
    <div key={i} className={styles.metricCell} aria-hidden="true">
      <span className={styles.metricLabel}>&nbsp;</span>
      <span className={`${styles.skeleton} ${styles.metricValueSkeleton}`} />
      <span className={styles.detail}>&nbsp;</span>
    </div>
  );

  return (
    <>
      {/* 기간 줄: 제목 · 기간 · 기간 선택 (캔버스 S-02 위쪽) */}
      <div className={`${styles.periodBar} ${styles.areaPeriod}`}>
        <div className={styles.sectionHead}>
          <h2 id="revisit-heading" ref={heading} tabIndex={-1} className={styles.sectionTitle}>
            재방문 지표
          </h2>
          {/* #691: 데이터가 오기 전에도 같은 줄을 그려 자리를 잡는다 (화면 밀림 방지). 그동안은 안 보이고 화면 읽기에서도 뺀다 */}
          <p className={`${styles.period} ${metrics ? "" : styles.periodPending}`} aria-hidden={metrics ? undefined : true}>
            기간: {metrics?.from ?? period.from} ~ {metrics?.to ?? period.to}
          </p>
          <div className={styles.periodPicker}>
            <SegmentedControl label="기간" options={PERIOD_OPTIONS} value={kind} onChange={choose} />
            <span className={styles.periodGuide}>{PERIOD_GUIDE}</span>
          </div>
        </div>
        {kind === "custom" && (
          <form className={styles.periodForm} onSubmit={applyCustom} noValidate>
            <TextField
              label="시작일"
              type="date"
              max={today}
              value={draft.from}
              onChange={(from) => setDraft((d) => ({ ...d, from }))}
              error={draftError?.field === "from" ? draftError.message : undefined}
            />
            <TextField
              label="종료일"
              type="date"
              max={today}
              value={draft.to}
              onChange={(to) => setDraft((d) => ({ ...d, to }))}
              error={draftError?.field === "to" ? draftError.message : undefined}
            />
            <Button type="submit" variant="secondary">
              적용
            </Button>
          </form>
        )}
      </div>

      {/* 큰 카드: 위 추이, 아래 지표 4칸 */}
      <Card id="trend-heading" title="재방문율 추이" area={styles.areaMain} busy={trends.loading || metrics === null}>
        {trendFallback ?? (trendData && <TrendChart data={trendData} />)}
        <div className={styles.metricRow}>
          {error ? (
            <ErrorState message={error.message} onRetry={retryMetrics} />
          ) : (
            <div className={styles.loadingHost}>
              <div className={styles.metricGrid}>
                {(metrics ? revisitCards(metrics) : null)?.map((c) => (
                  <div key={c.label} className={styles.metricCell}>
                    <span className={styles.metricLabel}>{c.label}</span>
                    {c.value === null ? (
                      <span className={styles.empty}>{METRICS_COPY.empty}</span>
                    ) : (
                      <>
                        <strong className={styles.metricValue}>{c.value}</strong>
                        {c.detail && <span className={styles.detail}>{c.detail}</span>}
                      </>
                    )}
                  </div>
                )) ??
                  [0, 1, 2, 3].map(metricCellSkeleton)}
              </div>
              {metrics === null && (
                <p className={`${styles.status} ${styles.statusOverlay}`} role="status">
                  {LOADING}
                </p>
              )}
            </div>
          )}
        </div>
      </Card>

      <Card id="distribution-heading" title="예정일 대비 실제 방문 분포" area={styles.areaDistribution} busy={trends.loading}>
        {distributionFallback ?? (trendData && <DistributionBars data={trendData} />)}
      </Card>

      {/* 지표를 불러오는 중에도 두 카드 자리를 남겨 가운데 세 카드 크기를 맞춘다 (#541).
          불러오는 중에는 스켈레톤, 실패하면 비워 둔다 (실패 안내 · [다시 시도]는 큰 카드가 한다, PR #552 리뷰) */}
      <Card id="result-heading" title="연락 결과별 재방문 전환" area={styles.areaResult} busy={metricsLoading}>
        {metricsLoading && cardSkeleton}
        {metrics &&
          (hasContacts(metrics) ? (
            <>
              <ResultBars rows={resultRows(metrics)} />
              <p className={styles.note}>{METRICS_COPY.resultNote}</p>
            </>
          ) : (
            <p className={styles.empty}>{METRICS_COPY.empty}</p>
          ))}
      </Card>
      <Card id="method-heading" title="연락 방법별 전환" area={styles.areaMethod} busy={metricsLoading}>
        {metricsLoading && cardSkeleton}
        {metrics &&
          (hasContacts(metrics) ? (
            <>
              <MethodBoxes rows={methodRows(metrics)} />
              <p className={styles.note}>{METRICS_COPY.methodNote}</p>
            </>
          ) : (
            <p className={styles.empty}>{METRICS_COPY.empty}</p>
          ))}
      </Card>

      <Card id="reservation-heading" title="예약 지표" area={styles.areaReservation} busy={reservation.loading}>
        {reservation.failure && !reservationData ? (
          <ErrorState
            message={reservation.failure.message}
            onRetry={reservation.failure.retry ? reservation.retry : undefined}
            retrying={reservation.loading}
          />
        ) : !reservationData || reservation.loading ? (
          // 기간을 바꾸면 훅이 옛 기간 값을 들고 있으므로, 다시 읽는 동안은 숫자 대신 스켈레톤 (PR #529 리뷰)
          <div className={styles.loadingHost}>
            <div className={styles.metricGrid}>{[0, 1, 2].map(metricCellSkeleton)}</div>
            <p className={`${styles.status} ${styles.statusOverlay}`} role="status">
              {LOADING}
            </p>
          </div>
        ) : (
          <div className={styles.metricGrid}>
            {reservationCells(reservationData).map((c) => (
              <div key={c.label} className={styles.metricCell}>
                <span className={styles.metricLabel}>{c.label}</span>
                <strong className={styles.metricValue}>{c.value ?? "-"}</strong>
                <span className={styles.detail}>{c.detail}</span>
              </div>
            ))}
          </div>
        )}
      </Card>
    </>
  );
}
