"use client";

import { Fragment, useEffect, useRef, useState } from "react";
import { ChevronLeft, ChevronRight } from "lucide-react";
import { Badge } from "@/components/ui/Badge";
import { Button } from "@/components/ui/Button";
import { ErrorState } from "@/components/ui/ErrorState";
import { PageGuide } from "@/components/ui/PageGuide";
import { SegmentedControl } from "@/components/ui/SegmentedControl";
import { Select } from "@/components/ui/Select";
import { TextField } from "@/components/ui/TextField";
import { Toast } from "@/components/ui/Toast";
import { fetchVaccineTypes, type VaccineTypeOption } from "@/lib/api/customer";
import {
  fetchGroomers,
  fetchReservationSettings,
  getReservations,
  type Groomer,
  type ReservationLine,
  type ReservationSettings,
} from "@/lib/api/reservation";
import { useQueryWithRetry } from "@/lib/hooks/useQueryWithRetry";
import { addDays, todayKst, weekOf } from "@/lib/utils/date";
import type { Role } from "@/types/common";
import { availableStarts, nowKstHhmm, slotStarts, SLOT_MINUTES, toHhmm, weekdayOf } from "@/features/contact/reservation/reservationSlots";
import { needsNoShowCheck } from "./noShow";
import { ReservationModal, type ModalMode } from "./ReservationModal";
import { blockLabel, byDay, dayLabel, gridRange, groupsOf, NEEDS_CHECK_LABEL, placeDay, STATUS_LABEL, weekDays, type ServiceFilter } from "./reservationView";
import styles from "./reservation.module.css";

// 예약 탭 시간표 (#433, FR-RSV-001 · 002, POL-RSV-002 · 003 · 005 · 009 · 010 · 015). 일간 · 주간, 전체 · 접종 · 미용 · 접종 종류 필터.
// 만들기 · 고치기 · 취소 · 노쇼는 데스크 · 관리자만 (서버도 403). 미용사는 보기만 하고 서버가 칸을 가린다 (#432).
// 제목 아래 안내는 정책 4-4 S-12 (역할마다 다름, #507).
type View = "DAY" | "WEEK";

/** 일간 줄: 설정의 30분 칸 + 그 밖 시각에 시작하는 이미 잡힌 예약 (POL-RSV-006 · 007) */
function daySlots(slots: string[], dayLines: ReservationLine[]): string[] {
  return [...new Set([...slots, ...dayLines.map((r) => r.startTime)])].sort();
}

/** 예약 없는 날: 정책 4장 표에 없는 빈 상태라 POL-ERR-008 공통 문구 */
const EMPTY_DAY = "아직 기록이 없습니다.";

/** 시간 격자 한 시간의 높이(px). 30분 칸(POL-RSV-005)이 48px이라 두 줄이 들어간다 (#604) */
const HOUR_PX = 96;
const px = (minutes: number) => (minutes / 60) * HOUR_PX;
/** 일간 한 칸에 이만큼 이상이면 '외 N건'으로 접는다 (사용자 요청, #604) */
const FOLD_FROM = 3;
/** 설정을 못 읽었을 때 격자 범위 (설정 기본값과 같은 10:00~19:00, POL-RSV-004) */
const DEFAULT_HOURS = { openTime: "10:00", closeTime: "19:00" };

/**
 * 미용 모드 (S-11, #573): 미용 예약만 보이고(서비스 필터 없음), 예약을 만들거나 바꾸지 않는다.
 * 예약 칸을 누르면 onPick으로 넘겨 미용 화면이 미용 기록을 연다. reloadKey가 바뀌면 시간표를 다시 부른다 (기록 뒤).
 */
export interface GroomingMode {
  onPick: (line: ReservationLine) => void;
  reloadKey: number;
}

export function ReservationScreen({ role, grooming }: { role: Role; grooming?: GroomingMode }) {
  // 미용 모드에서는 역할과 상관없이 예약을 만들지 않는다 (예약은 S-12에서)
  const canWrite = !grooming && (role === "ADMIN" || role === "DESK");
  // '확인 필요'(시작 + 30분)가 화면을 그대로 두어도 바뀌게 30초마다 지금 시각을 다시 읽는다 (POL-RSV-010, PR #466 CodeRabbit 리뷰)
  const [now, setNow] = useState(() => new Date());
  useEffect(() => {
    const timer = setInterval(() => setNow(new Date()), 30_000);
    return () => clearInterval(timer);
  }, []);
  const today = todayKst(now);
  const [date, setDate] = useState(today);
  const [view, setView] = useState<View>("DAY");
  const [filter, setFilter] = useState<ServiceFilter>("ALL");
  const [vaccineTypeId, setVaccineTypeId] = useState("");
  const [reload, setReload] = useState(0);
  const [modal, setModal] = useState<ModalMode | null>(null);
  // 펼친 '외 N건' (#604). 주간 격자는 '날짜#묶음 번호', 일간 줄은 '날짜@시각'
  const [expanded, setExpanded] = useState<Set<string>>(() => new Set());
  const [toast, setToast] = useState<string | null>(null);
  const pendingNotice = useRef<{ text: string; reload: number } | null>(null);
  // 설정 · 미용사 · 접종 종류는 함께 불러오고, 실패하면 빈 선택지로 숨기지 않고 오류와 [다시 시도]를 보인다 (POL-ERR-001, PR #466 CodeRabbit 리뷰)
  const options = useQueryWithRetry(
    () => Promise.all([fetchReservationSettings(), fetchGroomers(), fetchVaccineTypes()]),
    [],
  );
  const settings: ReservationSettings | null = options.data?.[0] ?? null;
  const groomers: Groomer[] = options.data?.[1] ?? [];
  const vaccineTypes: VaccineTypeOption[] = options.data?.[2] ?? [];

  const range = view === "DAY" ? { start: date, end: date } : weekOf(date);
  const service = grooming ? "GROOMING" : filter === "ALL" ? undefined : filter;
  const typeId = filter === "VACCINE" && vaccineTypeId ? Number(vaccineTypeId) : undefined;
  // 조회 조건 키: 날짜 · 보기 · 서비스 · 접종 종류. 같은 조건 다시 부르기(reload)는 빼서 저장 뒤 깜빡이지 않게 한다 (#636)
  const queryKey = `${range.start}|${range.end}|${service ?? ""}|${typeId ?? ""}`;
  const lines = useQueryWithRetry(
    () =>
      getReservations(range.start, range.end, service, typeId).then(
        (result) => {
          // 새로 불러오기에 성공한 뒤에 '화면을 새로 불러왔습니다' 안내를 보인다 (PR #508 CodeRabbit 리뷰)
          // 이 재조회(reload 번호)가 기다리던 안내만 보인다: 앞서 시작된 늦은 조회가 대신 띄우거나 지우지 않게 (PR #508 CodeRabbit 리뷰)
          if (pendingNotice.current?.reload === reload) {
            setToast(pendingNotice.current.text);
            pendingNotice.current = null;
          }
          return { key: queryKey, result };
        },
        (error: unknown) => {
          if (pendingNotice.current?.reload === reload) pendingNotice.current = null;
          throw error;
        },
      ),
    [range.start, range.end, service, typeId, reload, grooming?.reloadKey],
  );
  const nowHhmm = nowKstHhmm(now);
  // 조건을 바꾼 직후 응답 전에는 이전 결과를 새 조건의 것으로 보이지 않는다: 찬 칸이 빈 칸 · 예약 버튼으로 보이지 않게 (#636)
  const shown = lines.data?.key === queryKey ? lines.data.result : null;
  const days = byDay(shown ?? []);
  // 조회 중이거나 실패했을 때(data 없음)는 빈 목록이 아니다: 빈 칸 예약 버튼과 빈 상태 문구는 조회에 성공했을 때만 (PR #487 CodeRabbit 리뷰)
  const loaded = shown !== null;
  // 빈 칸 버튼은 지금 예약할 수 있는 칸에만 (지난 시각 · 쉬는 날 · 2개월 넘음 빼고, 모달 시간 고르기와 같은 기준)
  const open = settings ? availableStarts(date, today, nowHhmm, settings, SLOT_MINUTES) : [];
  const step = view === "DAY" ? 1 : 7;

  /**
   * 예약 카드 하나 (#604). place: 주간 격자의 그 시각 자리(시작~끝 높이)에 시각 · 이름 · 접종 종류만 (칸이 좁다, 전체는 title).
   * row: 일간에서 '외 N건'으로 접은 대표 카드, 시각 · 이름 · 배지를 한 줄로. listed: 주간 '외 N건' 펼친 목록 안의 한 장.
   * 아무것도 없으면 일간 줄 안의 한 장.
   */
  function block(r: ReservationLine, { place, grouped = false, listed = false, row = false }: {
    place?: { top: number; height: number }; grouped?: boolean; listed?: boolean; row?: boolean;
  } = {}) {
    const inactive = r.status !== "BOOKED" && r.status !== "VISITED";
    const brief = !!place;
    // 주간 카드는 좁아 배지 대신 상태 글자 한 줄만 (확인 필요가 먼저, POL-RSV-010 · CMP-R02, PR #609 리뷰)
    const needsCheck = needsNoShowCheck(r, today, nowHhmm);
    const mark = needsCheck ? NEEDS_CHECK_LABEL : r.status !== "BOOKED" ? STATUS_LABEL[r.status] : null;
    const badges = (
      <span className={styles.blockBadges}>
        {r.status !== "BOOKED" && <Badge tone="neutral">{STATUS_LABEL[r.status]}</Badge>}
        {needsCheck && <Badge tone="warning">{NEEDS_CHECK_LABEL}</Badge>}
      </span>
    );
    return (
      <button key={r.reservationId} type="button" style={place && { top: px(place.top), height: px(place.height) }}
        title={`${r.startTime}~${r.endTime} ${blockLabel(r)}${mark ? ` · ${mark}` : ""}`} disabled={!!grooming && inactive}
        onClick={() => (grooming ? grooming.onPick(r) : setModal({ kind: "view", line: r }))}
        className={`${styles.block} ${place ? styles.placed : listed ? styles.listed : ""} ${row ? styles.shortRow : ""} ${grouped ? styles.grouped : ""} ${r.serviceType === "GROOMING" ? styles.grooming : styles.vaccine} ${inactive ? styles.inactive : ""}`}>
        <span className={styles.blockTime}>{r.startTime}~{r.endTime}</span>
        <span className={styles.blockLabel}>{blockLabel(r)}</span>
        {r.serviceType === "GROOMING" && !row && !brief && <span className={styles.blockSub}>{r.groomer?.name ?? "미정"}</span>}
        {!brief && badges}
        {brief && mark && <span className={`${styles.blockMark} ${needsCheck ? styles.blockMarkWarn : ""}`}>{mark}</span>}
      </button>
    );
  }

  /** 펼친 '외 N건' 묶음 (그날 · 묶음 번호) */
  const toggleMore = (key: string) =>
    setExpanded((open) => {
      const next = new Set(open);
      if (!next.delete(key)) next.add(key);
      return next;
    });

  return (
    <div className={styles.screen}>
      <div className={styles.head}>
        <h1 className={styles.title}>{grooming ? "미용" : "예약관리"}</h1>
        {canWrite && settings && (
          <Button onClick={() => setModal({ kind: "create", date })}>예약 만들기</Button>
        )}
      </div>
      <PageGuide screen={grooming ? "S-11" : canWrite ? "S-12" : "S-12-GROOMER"} />

      <div className={styles.toolbar}>
        <div className={styles.dateNav}>
          {/* 날짜 고르기를 맨 앞에 (#672) */}
          <TextField label="날짜" type="date" value={date} onChange={(d) => d && setDate(d)} />
          {grooming ? (
            // 미용 화면은 오늘 기준 어제 · 오늘 · 내일로 바로 간다 (#573)
            <>
              <Button variant="secondary" size="sm" onClick={() => setDate(addDays(today, -1))}>어제</Button>
              <Button variant="secondary" size="sm" onClick={() => setDate(today)}>오늘</Button>
              <Button variant="secondary" size="sm" onClick={() => setDate(addDays(today, 1))}>내일</Button>
            </>
          ) : (
            <>
              {/* 이전 · 다음은 화살표로, 이름은 화면 읽기용으로 남긴다 (#672) */}
              <Button variant="secondary" size="sm" aria-label="이전" title="이전" onClick={() => setDate(addDays(date, -step))}>
                <ChevronLeft size={16} aria-hidden="true" />
              </Button>
              <Button variant="secondary" size="sm" onClick={() => setDate(today)}>오늘</Button>
              <Button variant="secondary" size="sm" aria-label="다음" title="다음" onClick={() => setDate(addDays(date, step))}>
                <ChevronRight size={16} aria-hidden="true" />
              </Button>
            </>
          )}
        </div>
        {/* 보기 · 서비스는 B-03 탭처럼 밑줄 탭 모양 (#604) */}
        <SegmentedControl<View> variant="underline" label="보기" options={[{ value: "DAY", label: "일간" }, { value: "WEEK", label: "주간" }]}
          value={view} onChange={setView} />
        {!grooming && (
          <SegmentedControl<ServiceFilter> variant="underline" label="서비스"
            options={[{ value: "ALL", label: "전체" }, { value: "VACCINE", label: "접종" }, { value: "GROOMING", label: "미용" }]}
            value={filter} onChange={setFilter} />
        )}
        {!grooming && filter === "VACCINE" && (
          <Select label="접종 종류" options={[{ value: "", label: "전체" }, ...vaccineTypes.map((t) => ({ value: String(t.vaccineTypeId), label: t.name }))]}
            value={vaccineTypeId} onChange={setVaccineTypeId} />
        )}
      </div>

      {options.failure && <ErrorState message={options.failure.message} onRetry={options.failure.retry ? options.retry : undefined} />}
      {lines.failure && <ErrorState message={lines.failure.message} onRetry={lines.failure.retry ? lines.retry : undefined} />}

      {view === "DAY" && settings && (
        <section className={styles.card} aria-label={`${dayLabel(date)} 시간표`}>
          <h2 className={styles.dayTitle}>{dayLabel(date)}</h2>
          {/* 30분 칸마다 한 줄, 그 칸에 시작하는 예약을 나란히 둔다 (POL-RSV-005). 빈 칸 버튼은 지금 예약할 수 있는 칸에만 */}
          <ol className={styles.slots}>
            {daySlots(slotStarts(settings, SLOT_MINUTES), days.get(date) ?? []).map((slot) => {
              const here = (days.get(date) ?? []).filter((r) => r.startTime === slot);
              // 한 칸에 3건 이상이면 맨 앞 한 장(한 줄) + '외 N건'으로 접고, 누르면 그 칸에서 펼친다 (#604)
              const key = `${date}@${slot}`;
              const many = here.length >= FOLD_FROM;
              const isOpen = expanded.has(key);
              return (
                <li key={slot} className={styles.slot}>
                  <span className={styles.slotTime}>{slot}</span>
                  <div className={styles.slotBlocks}>
                    {many && !isOpen ? (
                      <div className={styles.slotFold}>
                        {block(here[0], { grouped: true, row: true })}
                        <button type="button" className={styles.moreChip} aria-expanded={false}
                          aria-label={`${blockLabel(here[0])} 외 ${here.length - 1}건 펼치기`} onClick={() => toggleMore(key)}>
                          외 {here.length - 1}건
                        </button>
                      </div>
                    ) : (
                      here.map((r) => block(r))
                    )}
                    {many && isOpen && (
                      <Button variant="ghost" size="sm" aria-expanded onClick={() => toggleMore(key)}>접기</Button>
                    )}
                    {/* 빈 칸을 누르면 그 날짜 · 시각으로 예약 만들기 (POL-RSV-002, PR #465 CodeRabbit 리뷰). 미용사는 보기만 */}
                    {canWrite && loaded && here.length === 0 && open.includes(slot) && (
                      <button type="button" className={styles.emptySlot} aria-label={`${slot} 예약 만들기`}
                        onClick={() => setModal({ kind: "create", date, startTime: slot })} />
                    )}
                  </div>
                </li>
              );
            })}
          </ol>
        </section>
      )}

      {/* 주간 시간 격자 (#604): 왼쪽 시각 눈금, 위 요일 · 날짜(양옆 ‹ › 로 한 주씩), 예약은 시작~끝 높이의 카드.
          시간이 겹치면 맨 앞 하나 + '외 N건', 누르면 그 아래로 펼친다. 일간은 위 30분 줄 목록.
          세로 범위는 영업시간에 그 밖에 잡힌 예약까지 (이미 잡힌 예약은 그대로 보인다, POL-RSV-006 · 007 · 023, PR #481 · #487 리뷰) */}
      {view === "WEEK" && (() => {
        const shown = weekDays(date);
        const shownLines = shown.flatMap((d) => days.get(d) ?? []);
        const hours = settings ?? DEFAULT_HOURS;
        const span = gridRange(hours.openTime, hours.closeTime, shownLines);
        const marks: number[] = [];
        for (let t = span.start; t < span.end; t += 60) marks.push(t);
        // 맨 끝 36px 칸은 머리의 › 화살표 자리 (#604)
        const columns = `56px repeat(${shown.length}, minmax(0, 1fr)) 36px`;
        const openGroups: { key: string; day: string; group: ReturnType<typeof placeDay> }[] = [];
        return (
          <section className={styles.calendar} aria-label="주간 예약">
            {loaded && shownLines.length === 0 && <p className={styles.empty}>{EMPTY_DAY}</p>}
            <div className={styles.calScroll}>
              <div className={styles.calHead} style={{ gridTemplateColumns: columns }}>
                {/* 날짜 양옆 화살표: 한 주씩 옮긴다 (#604) */}
                <button type="button" className={styles.calArrow} aria-label="이전 주" onClick={() => setDate(addDays(date, -step))}>
                  <ChevronLeft size={20} aria-hidden="true" />
                </button>
                {shown.map((d) => {
                  const [, m, day] = d.split("-").map(Number);
                  const weekday = weekdayOf(d);
                  const label = (
                    <>
                      <span className={styles.calWeekday}>{weekday}</span>
                      <span className={styles.calDate}>{m}/{day}</span>
                    </>
                  );
                  return (
                    // 오늘은 요일 머리를 강조한다 (예전 칸 테두리는 가로 스크롤에 잘렸다)
                    <h2 key={d} className={`${styles.calDay} ${d === today ? styles.calToday : ""}`} aria-current={d === today ? "date" : undefined}>
                      <button type="button" className={styles.dayLink} aria-label={`${dayLabel(d)} 일간으로 보기`} onClick={() => { setDate(d); setView("DAY"); }}>{label}</button>
                    </h2>
                  );
                })}
                <button type="button" className={styles.calArrow} aria-label="다음 주" onClick={() => setDate(addDays(date, step))}>
                  <ChevronRight size={20} aria-hidden="true" />
                </button>
              </div>
              <div className={styles.calBody} style={{ gridTemplateColumns: columns, height: px(span.end - span.start) }}>
                <div className={styles.calHours} aria-hidden="true">
                  {marks.map((t) => <span key={t} style={{ top: px(t - span.start) }}>{toHhmm(t)}</span>)}
                </div>
                {shown.map((d) => {
                  const dayLines = days.get(d) ?? [];
                  return (
                    <div key={d} className={`${styles.calCol} ${d === today ? styles.calColToday : ""}`}>
                      {groupsOf(placeDay(dayLines, span.start)).map((g) => {
                        const [first, ...rest] = g;
                        const key = `${d}#${first.group}`;
                        const isOpen = expanded.has(key);
                        if (isOpen) openGroups.push({ key, day: d, group: g });
                        return (
                          <Fragment key={key}>
                            {/* 시간표에는 맨 앞 하나만, 펼친 묶음은 시간표 아래 목록에 (다른 시각을 가리지 않는다) */}
                            {block(first.line, { place: first, grouped: rest.length > 0 })}
                            {rest.length > 0 && (
                              <button type="button" className={styles.moreChip} style={{ top: px(first.top) + 4 }}
                                aria-expanded={isOpen} aria-controls={`more-${key}`}
                                aria-label={`${blockLabel(first.line)} 외 ${rest.length}건 ${isOpen ? "접기" : "펼치기"}`}
                                onClick={() => toggleMore(key)}>
                                {/* 칸이 좁으면(주간 · 태블릿) 짧게 '+N' (CSS 컨테이너 쿼리) */}
                                <span className={styles.moreLong}>{isOpen ? "접기" : `외 ${rest.length}건`}</span>
                                <span className={styles.moreShort} aria-hidden="true">{isOpen ? "−" : `+${rest.length}`}</span>
                              </button>
                            )}
                          </Fragment>
                        );
                      })}
                    </div>
                  );
                })}
                <span />
              </div>
            </div>
            {/* 펼친 '외 N건': 시간표 바로 아래에 그 묶음 예약 전체를 넓게 (#604) */}
            {openGroups.map(({ key, day, group }) => (
              <div key={key} id={`more-${key}`} className={styles.morePanel}>
                <div className={styles.morePanelHead}>
                  <h3>{dayLabel(day)} {group[0].line.startTime} 예약 {group.length}건</h3>
                  <Button variant="ghost" size="sm" onClick={() => toggleMore(key)}>접기</Button>
                </div>
                <ul className={styles.moreItems}>
                  {group.map((p) => <li key={p.line.reservationId}>{block(p.line, { listed: true })}</li>)}
                </ul>
              </div>
            ))}
          </section>
        );
      })()}

      {modal && settings && (
        <ReservationModal
          key={modal.kind === "view" ? modal.line.reservationId : "create"}
          mode={modal}
          canWrite={canWrite}
          settings={settings}
          groomers={groomers}
          vaccineTypes={vaccineTypes}
          today={today}
          nowHhmm={nowHhmm}
          onClose={() => setModal(null)}
          onChanged={(notice) => {
            setModal(null);
            pendingNotice.current = notice ? { text: notice, reload: reload + 1 } : null;
            setReload(reload + 1);
          }}
        />
      )}
      {toast && <Toast message={toast} onClose={() => setToast(null)} />}
    </div>
  );
}
