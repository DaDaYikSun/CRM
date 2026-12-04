"use client";

import { useCallback, useEffect, useRef, useState, type CSSProperties } from "react";
import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { Badge } from "@/components/ui/Badge";
import { ErrorState } from "@/components/ui/ErrorState";
import { PageGuide } from "@/components/ui/PageGuide";
import { TextField } from "@/components/ui/TextField";
import { Toast } from "@/components/ui/Toast";
import { loadFailure, type Failure } from "@/lib/api/failure";
import { fetchMe } from "@/lib/api/auth";
import { getGrooming, type GroomingPage, type GroomingTab } from "@/lib/api/grooming";
import { getReservations, type ReservationLine } from "@/lib/api/reservation";
import { todayKst } from "@/lib/utils/date";
import { TODAY_RESERVATION_COPY, countMine, groomingTimes } from "@/features/reservation/todayReservations";
import { ageLabel } from "@/features/search/age";
import type { Role } from "@/types/common";
import { GroomingPanel } from "./GroomingPanel";
import { GROOMING_COPY, TABS, dayTabLabel, filterLines, groomingBadge, type GroomingBadge } from "./groomingRules";
import styles from "./grooming.module.css";

const BADGE_TONE: Record<NonNullable<GroomingBadge>, "brand" | "warning" | "danger" | "success"> = {
  today: "brand",
  late: "warning",
  missed: "danger",
  done: "success",
};

const PANEL_ID = "grooming-panel";

/** 1 이상 정수만. 1.5 · abc · 0이면 1쪽 (서버는 400, PR #237 리뷰) */
function parsePage(raw: string | null): number {
  const n = Number(raw);
  return Number.isInteger(n) && n >= 1 ? n : 1;
}

function parseTab(raw: string | null): GroomingTab {
  return raw === "week" ? "week" : "today";
}

/** 'YYYY-MM-DD' 모양만. 이번 주 밖이면 서버가 400 (#542) */
function parseDay(raw: string | null): string | null {
  return raw && /^\d{4}-\d{2}-\d{2}$/.test(raw) ? raw : null;
}

// S-11 미용 (FR-VIS-002, 화면 설계 SCR-S11, #155). 미용사의 로그인 뒤 첫 화면이고 데스크 · 관리자도 연다 (POL-ACC-007 · 011).
// 오늘 · 이번 주 기준과 정렬은 서버가 한국 시간으로 정한다 (연락 대상과 같음). 오늘 미용한 아이는 '미용 완료'로 목록 아래에 남는다.
// 줄을 누르면 목록 오른쪽에 그 줄 높이에서 선택한 아이가 펼쳐진다. 좁은 화면은 줄 바로 아래 (#535). 펼친 줄을 다시 누르면 닫는다.
// 처음에는 첫 아이를 고른다 (SCR-S11-03). 기록하면 목록 · 탭 숫자를 다시 부른다.
// 이번 주 탭은 요일 탭(월~일)으로 나눠 본다. 처음에는 오늘 요일. 지난 예정은 오늘 요일 탭에 보인다 (#542 [제안]).
// '아이 찾기'는 탭 위에 두고, 지금 보이는 쪽 안에서 아이 이름 · 보호자 이름 · 번호 뒤 4자리로 거른다. 병원 전체 검색은 위쪽 검색창(S-05).
export function GroomingScreen({ role }: { role: Role }) {
  const params = useSearchParams();
  const tab = parseTab(params.get("tab"));
  const page = parsePage(params.get("page"));
  const today = todayKst();
  // 이번 주 탭은 늘 하루를 고른 채로 부른다. 주소에 없으면 오늘 (#542)
  const day = tab === "week" ? (parseDay(params.get("day")) ?? today) : null;
  const [data, setData] = useState<GroomingPage | null>(null);
  const [counts, setCounts] = useState<Partial<Record<GroomingTab, number>>>({});
  const [error, setError] = useState<Failure | null>(null);
  const [attempt, setAttempt] = useState(0);
  const [reload, setReload] = useState(0);
  const [selected, setSelected] = useState<number | null>(null);
  const autoPicked = useRef(false); // 이 탭 · 쪽에서 첫 아이를 이미 골랐는지 (SCR-S11-03)
  const [query, setQuery] = useState("");
  const [toast, setToast] = useState<string | null>(null);
  const heading = useRef<HTMLHeadingElement>(null);
  // 오늘 미용 예약 (#437, K26): 미용사 '오늘 내 예약 n건'과 줄 배지. 못 불러오면 숫자 · 배지만 빼고 목록은 그대로 둔다
  const [reservations, setReservations] = useState<ReservationLine[] | null>(null);
  const [myStaffId, setMyStaffId] = useState<number | null>(null);
  const [reservationsFailed, setReservationsFailed] = useState(false);

  // 탭 · 쪽이 바뀌면 이전 줄과 선택을 비운다. 기록 뒤 다시 부를 때(reload)는 비우지 않아 목록이 깜빡이지 않는다
  useEffect(() => {
    setData(null);
    setSelected(null);
    autoPicked.current = false;
  }, [tab, page, day]);

  useEffect(() => {
    let stale = false;
    setError(null);
    const other: GroomingTab = tab === "today" ? "week" : "today";
    getGrooming(tab, page, day ?? undefined)
      .then((list) => {
        if (stale) return;
        setData(list);
        // 요일을 고른 이번 주 탭의 total은 그날 수라, 탭 숫자는 요일 수의 합으로 (#542)
        const tabTotal = list.dayCounts ? Object.values(list.dayCounts).reduce((a, b) => a + b, 0) : list.total;
        setCounts((c) => ({ ...c, [tab]: tabTotal }));
        // 처음에는 첫 아이를 고른다. 고른 아이가 이 쪽에 없으면 그대로 둔다 (기록 뒤 '미용 완료'로 남아 있음)
        // 탭 · 쪽마다 한 번만 고른다. 사용자가 닫은 뒤 기록 · 다시 시도로 다시 읽어도 다시 열지 않는다 (PR #536 리뷰)
        if (!autoPicked.current) {
          autoPicked.current = true;
          setSelected((s) => s ?? list.items[0]?.petId ?? null);
        }
      })
      .catch((e: unknown) => {
        if (stale) return;
        // 기록 뒤 다시 읽기가 실패해도 보던 목록은 둔다 (처음 읽기 실패면 data가 이미 비어 있음)
        setError(loadFailure(e));
      });
    // 다른 탭 숫자만 쓰므로 실패하면 숫자만 비운다
    getGrooming(other, 1)
      .then((list) => !stale && setCounts((c) => ({ ...c, [other]: list.total })))
      .catch(() => !stale && setCounts((c) => ({ ...c, [other]: undefined })));
    return () => {
      stale = true;
    };
  }, [tab, page, day, reload, attempt]);

  useEffect(() => {
    let stale = false;
    Promise.all([getReservations(today, today, "GROOMING"), role === "GROOMER" ? fetchMe() : Promise.resolve(null)])
      .then(([lines, me]) => {
        if (stale) return;
        setReservations(lines);
        setReservationsFailed(false);
        setMyStaffId(me?.staffId ?? null);
      })
      .catch(() => {
        if (stale) return;
        setReservations(null);
        setReservationsFailed(true);
      });
    return () => {
      stale = true;
    };
  }, [today, role, reload, attempt]);
  const resTimes = reservations ? groomingTimes(reservations) : new Map<number, string>();

  const retry = () => {
    heading.current?.focus(); // [다시 시도]가 사라져도 포커스를 잃지 않게 (PR #213 리뷰)
    setAttempt((n) => n + 1);
  };
  const closeToast = useCallback(() => setToast(null), []);
  const onSaved = useCallback((message: string) => {
    setToast(message);
    setReload((n) => n + 1);
  }, []);

  const href = (t: GroomingTab, p = 1, d: string | null = null) =>
    `/grooming?tab=${t}${d ? `&day=${d}` : ""}${p > 1 ? `&page=${p}` : ""}`;
  const hasRows = !!data && data.items.length > 0;
  const rows = data ? filterLines(data.items, query) : [];
  const from = hasRows ? (data.page - 1) * data.size + 1 : 0;
  const to = hasRows ? from + data.items.length - 1 : 0;
  const rowsFound = rows.length;
  const selIdx = rows.findIndex((l) => l.petId === selected);
  // key: 아이가 바뀌면 새로 만들어 이전 아이의 값 · 늦게 끝난 조회가 섞이지 않게 한다
  const panel = selected !== null && (
    <div id={PANEL_ID} className={styles.expand}>
      <GroomingPanel key={selected} petId={selected} role={role} onSaved={onSaved} />
    </div>
  );

  return (
    <div>
      <section className={styles.listCol} aria-label={GROOMING_COPY.listTitle}>
        <h1 ref={heading} tabIndex={-1}>
          {GROOMING_COPY.title}
        </h1>
        <PageGuide screen="S-11" />
        {reservationsFailed && <ErrorState onRetry={retry} />}
        {reservations && myStaffId !== null && (
          <p className={styles.sortNote}>
            <strong>{TODAY_RESERVATION_COPY.mine(countMine(reservations, myStaffId))}</strong>{" "}
            <Link href="/reservations">{TODAY_RESERVATION_COPY.mineLink}</Link>
          </p>
        )}
        {/* 아이 찾기는 탭 위 (#542). 지금 보이는 쪽 안에서 거른다 */}
        <div className={styles.find}>
          <TextField label="아이 찾기" type="search" value={query} onChange={setQuery}
            hint="아이 이름 · 보호자 이름 · 번호 뒤 4자리" />
        </div>
        <nav className={styles.tabs} aria-label="미용 예정 탭">
          {TABS.map((t) => (
            <Link key={t.value} href={href(t.value)} className={styles.tab} aria-current={t.value === tab ? "page" : undefined}>
              {t.label}
              {counts[t.value] !== undefined && ` ${counts[t.value]}`}
            </Link>
          ))}
        </nav>
        {data?.dayCounts && (
          <nav className={styles.tabs} aria-label="이번 주 요일 탭">
            {Object.entries(data.dayCounts).map(([d, n]) => (
              <Link key={d} href={href("week", 1, d)} className={styles.tab} aria-current={d === day ? "page" : undefined}>
                {dayTabLabel(d)} {n}
              </Link>
            ))}
          </nav>
        )}
        {error && <ErrorState message={error.message} onRetry={error.retry ? retry : undefined} />}
        {data && !hasRows && data.total === 0 && (
          <p className={styles.empty}>{tab === "week" ? GROOMING_COPY.emptyDay : GROOMING_COPY.empty[tab]}</p>
        )}
        {hasRows && <p className={styles.sortNote}>예정일이 오래 지난 순 · 오늘 미용한 아이는 아래</p>}
        {/* 줄과 선택한 아이를 한 판에 그린다. 선택한 아이는 늘 이 판의 마지막 자식이라 자리가 바뀌어도 새로 만들어지지 않는다
            (PR #536 리뷰). 넓은 화면: 오른쪽 칸에서 고른 줄 높이부터. 좁은 화면: 고른 줄 바로 아래.
            고른 아이가 목록에 없으면(찾기로 걸러짐 · 빈 목록) 맨 위 */}
        {(rowsFound > 0 || panel) && (
          <ul
            className={`${styles.list} ${selIdx >= 0 ? styles.attached : ""}`}
            style={{ "--rows": rowsFound } as CSSProperties}
          >
            {rows.map((line, i) => {
              const badge = groomingBadge(line, today);
              const open = selected === line.petId;
              return (
                <li key={line.petId} style={{ gridRow: i + 1, order: i * 2 }}>
                  <button
                    type="button"
                    className={`${styles.row} ${line.groomedToday ? styles.done : ""}`}
                    aria-expanded={open}
                    aria-controls={open ? PANEL_ID : undefined}
                    onClick={() => setSelected(open ? null : line.petId)}
                  >
                    <span className={styles.avatar} aria-hidden="true" />
                    <span className={styles.rowMain}>
                      <strong className={styles.rowName}>{line.petName}</strong>
                      <span className={`${styles.meta} ${styles.rowMeta}`}>
                        {line.breedName} · {line.coatTypeName} · {ageLabel(line.birthDate, today)} · {line.guardianName} ({line.phoneLast4})
                      </span>
                    </span>
                    {line.dueDate && <span className={styles.due}>{line.dueDate}</span>}
                    {resTimes.has(line.petId) && <Badge tone="brand">{TODAY_RESERVATION_COPY.badge(resTimes.get(line.petId)!)}</Badge>}
                    {badge && <Badge tone={BADGE_TONE[badge]}>{GROOMING_COPY.badge[badge]}</Badge>}
                  </button>
                </li>
              );
            })}
            {panel && (
              <li
                className={styles.slot}
                style={selIdx >= 0 ? { gridRow: `${selIdx + 1} / -1`, order: selIdx * 2 + 1 } : { order: -1 }}
              >
                {panel}
              </li>
            )}
          </ul>
        )}
        {data && data.total > 0 && (
          <nav className={styles.pager} aria-label="페이지">
            {hasRows && (
              <span>
                {from}–{to} / {data.total}마리 · {data.size}개씩
              </span>
            )}
            {data.page > 1 && <Link href={href(tab, Math.min(data.page - 1, Math.ceil(data.total / data.size)), day)}>이전</Link>}
            {hasRows && to < data.total && <Link href={href(tab, data.page + 1, day)}>다음</Link>}
          </nav>
        )}
      </section>
      {toast && <Toast message={toast} onClose={closeToast} />}
    </div>
  );
}
