"use client";

import { useEffect, useRef, useState } from "react";
import { ErrorState } from "@/components/ui/ErrorState";
import { PageGuide } from "@/components/ui/PageGuide";
import { loadFailure, type Failure } from "@/lib/api/failure";
import { getTargetSummary, type TargetSummary } from "@/lib/api/target";
import { getReservations, type ReservationLine } from "@/lib/api/reservation";
import { KST_TIME_ZONE, todayKst } from "@/lib/utils/date";
import { TODAY_RESERVATION_COPY, todaySummary } from "@/features/reservation/todayReservations";
import { MetricsSection } from "@/features/dashboard/MetricsSection";
import { CustomerGroupSection } from "@/features/dashboard/CustomerGroupSection";
import { WrongNumberSection } from "@/features/dashboard/WrongNumberSection";
import { StatCard, type StatCardTone } from "@/features/dashboard/StatCard";
import { CARD_LABEL, TODAY_CARD_TABS, targetsHref, todayCards } from "@/features/dashboard/todayCards";
import styles from "@/features/dashboard/dashboard.module.css";

// S-02 대시보드 (FR-DASH-001, 화면 설계 SCR-S02). 관리자 · 데스크의 로그인 뒤 첫 화면 (POL-ACC-007).
// 미용사는 middleware.ts가 권한 없음 화면을 보여 주고, 서버 summary도 403이다 (T3, NFR-SEC-002).
// ① 오늘 할 일 카드(#156), ② 재방문 지표 · ③ 연락 효과(#157, MetricsSection), ④ 번호 오류 모음(#170, WrongNumberSection).
// ① · ②③ · ④는 따로 불러서, 한쪽이 실패해도 다른 쪽은 보인다.
const LOADING = "숫자를 불러오는 중입니다."; // 정책 4-2 '숫자 불러오는 중 (S-02)'

// 카드 색 (디자인 캔버스 Main, #394): 오늘은 파란 강조, 누락은 붉은 바탕
const CARD_TONE: Record<(typeof TODAY_CARD_TABS)[number], StatCardTone> = { today: "primary", missed: "danger" };

const todayLabel = new Intl.DateTimeFormat("ko-KR", { timeZone: KST_TIME_ZONE, dateStyle: "full" });

export default function DashboardPage() {
  const [summary, setSummary] = useState<TargetSummary | null>(null);
  const [error, setError] = useState<Failure | null>(null);
  const [attempt, setAttempt] = useState(0);
  // 오늘 예약 카드 (#437): 따로 불러서 실패해도 다른 카드는 보인다
  const [reservations, setReservations] = useState<ReservationLine[] | null>(null);
  const [reservationsFailed, setReservationsFailed] = useState(false);
  const [reservationsAttempt, setReservationsAttempt] = useState(0);
  const heading = useRef<HTMLHeadingElement>(null);

  useEffect(() => {
    let stale = false;
    setReservations(null);
    setReservationsFailed(false);
    const today = todayKst();
    getReservations(today, today)
      .then((l) => !stale && setReservations(l))
      .catch(() => !stale && setReservationsFailed(true));
    return () => {
      stale = true;
    };
  }, [attempt, reservationsAttempt]);

  useEffect(() => {
    let stale = false;
    setSummary(null);
    setError(null);
    // 조회 실패는 api.get이 자동으로 한 번 다시 부른다 (POL-ERR-001)
    getTargetSummary()
      .then((s) => !stale && setSummary(s))
      .catch((e: unknown) => {
        if (stale) return;
        // 권한 없음(403)은 서버 문구 그대로 (T11), 그 밖은 조회 실패 + [다시 시도] (#168)
        setError(loadFailure(e));
      });
    return () => {
      stale = true;
    };
  }, [attempt]);

  return (
    <section>
      <div className={styles.head}>
        <div>
          <h1 ref={heading} tabIndex={-1} className={styles.title}>
            대시보드
          </h1>
          <PageGuide screen="S-02" />
        </div>
        <p className={styles.date}>{todayLabel.format(new Date())}</p>
      </div>

      {/* 오늘 할 일 카드 3개(오늘 연락 대상 · 누락 · 오늘 예약)를 재방문 지표 위에 가로 한 줄로 (#595, 예전 #398은 오른쪽 세로 열).
          읽는 순서는 오늘 할 일이 먼저 (8-1 5번) */}
      <div className={styles.layout}>
        <div className={styles.layoutToday}>
          {error ? (
            <ErrorState
              message={error.message}
              onRetry={
                error.retry
                  ? () => {
                      // 누르면 이 버튼이 사라지므로 포커스를 제목으로 옮겨 잃지 않게 한다
                      heading.current?.focus();
                      setAttempt((n) => n + 1);
                    }
                  : undefined
              }
            />
          ) : (
            <>
              <div className={styles.cards} aria-busy={summary === null}>
                {summary
                  ? todayCards(summary).map((c) => (
                      <StatCard
                        key={c.tab}
                        label={c.label}
                        value={c.value}
                        href={targetsHref(c.tab)}
                        linkLabel={c.linkLabel}
                        tone={CARD_TONE[c.tab as keyof typeof CARD_TONE]}
                        progress={c.progress}
                      />
                    ))
                  : TODAY_CARD_TABS.map((tab) => <StatCard key={tab} label={CARD_LABEL[tab]} loading />)}
                {/* 불러오는 동안에도 세 번째 칸 자리를 지킨다. 실패하면 아래 [다시 시도] */}
                {reservations ? (
                  <StatCard
                    label={TODAY_RESERVATION_COPY.cardLabel}
                    value={TODAY_RESERVATION_COPY.cardValue(todaySummary(reservations))}
                    href="/reservations"
                    linkLabel={TODAY_RESERVATION_COPY.cardLink}
                  />
                ) : (
                  !reservationsFailed && <StatCard label={TODAY_RESERVATION_COPY.cardLabel} loading />
                )}
              </div>
              {reservationsFailed && (
                <ErrorState
                  onRetry={() => {
                    heading.current?.focus(); // 누르면 이 버튼이 사라지므로 포커스를 제목으로 옮긴다
                    setReservationsAttempt((n) => n + 1);
                  }}
                />
              )}
              {summary === null && (
                <p className={styles.status} role="status">
                  {LOADING}
                </p>
              )}
            </>
          )}
        </div>
        <div className={styles.layoutMain}>
          <MetricsSection />
        </div>
      </div>
      <CustomerGroupSection />
      <WrongNumberSection />
    </section>
  );
}
