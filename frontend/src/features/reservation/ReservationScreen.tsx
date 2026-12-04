"use client";

import { useEffect, useRef, useState } from "react";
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
import { addDays, todayKst } from "@/lib/utils/date";
import type { Role } from "@/types/common";
import { availableStarts, nowKstHhmm, slotStarts, SLOT_MINUTES } from "@/features/contact/reservation/reservationSlots";
import { needsNoShowCheck } from "./noShow";
import { ReservationModal, type ModalMode } from "./ReservationModal";
import { blockLabel, byDay, dayLabel, NEEDS_CHECK_LABEL, STATUS_LABEL, weekDays, weekOf, type ServiceFilter } from "./reservationView";
import styles from "./reservation.module.css";

// 예약 탭 시간표 (#433, FR-RSV-001 · 002, POL-RSV-002 · 003 · 005 · 009 · 010 · 015). 일간 · 주간, 전체 · 접종 · 미용 · 접종 종류 필터.
// 만들기 · 고치기 · 취소 · 노쇼는 데스크 · 관리자만 (서버도 403). 미용사는 보기만 하고 서버가 칸을 가린다 (#432).
// 제목 아래 안내는 정책 4-4 S-12 (역할마다 다름, #507).
type View = "DAY" | "WEEK";

/** 일간 줄: 지금 설정의 30분 칸 + 그 밖에서 시작하는 그날 예약의 시각, 시간순 */
function daySlots(slots: string[], dayLines: ReservationLine[]): string[] {
  return [...new Set([...slots, ...dayLines.map((r) => r.startTime)])].sort();
}

/** 예약 없는 날: 정책 4장 표에 없는 빈 상태라 POL-ERR-008 공통 문구 */
const EMPTY_DAY = "아직 기록이 없습니다.";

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
          return result;
        },
        (error: unknown) => {
          if (pendingNotice.current?.reload === reload) pendingNotice.current = null;
          throw error;
        },
      ),
    [range.start, range.end, service, typeId, reload, grooming?.reloadKey],
  );
  const nowHhmm = nowKstHhmm(now);
  const days = byDay(lines.data ?? []);
  // 조회 중이거나 실패했을 때(data 없음)는 빈 목록이 아니다: 빈 칸 예약 버튼과 빈 상태 문구는 조회에 성공했을 때만 (PR #487 CodeRabbit 리뷰)
  const loaded = lines.data !== null;
  // 빈 칸 버튼은 지금 예약할 수 있는 칸에만 (지난 시각 · 쉬는 날 · 2개월 넘음 빼고, 모달 시간 고르기와 같은 기준)
  const open = settings ? availableStarts(date, today, nowHhmm, settings, SLOT_MINUTES) : [];
  const step = view === "DAY" ? 1 : 7;

  function block(r: ReservationLine) {
    const inactive = r.status !== "BOOKED" && r.status !== "VISITED";
    return (
      <button key={r.reservationId} type="button" disabled={!!grooming && inactive} onClick={() => (grooming ? grooming.onPick(r) : setModal({ kind: "view", line: r }))}
        className={`${styles.block} ${r.serviceType === "GROOMING" ? styles.grooming : styles.vaccine} ${inactive ? styles.inactive : ""}`}>
        <span className={styles.blockTime}>{r.startTime}~{r.endTime}</span>
        <span>{blockLabel(r)}</span>
        {r.serviceType === "GROOMING" && <span className={styles.blockSub}>{r.groomer?.name ?? "미정"}</span>}
        <span>
          {r.status !== "BOOKED" && <Badge tone="neutral">{STATUS_LABEL[r.status]}</Badge>}
          {needsNoShowCheck(r, today, nowHhmm) && <Badge tone="warning">{NEEDS_CHECK_LABEL}</Badge>}
        </span>
      </button>
    );
  }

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
          {grooming ? (
            // 미용 화면은 오늘 기준 어제 · 오늘 · 내일로 바로 간다 (#573)
            <>
              <Button variant="secondary" size="sm" onClick={() => setDate(addDays(today, -1))}>어제</Button>
              <Button variant="secondary" size="sm" onClick={() => setDate(today)}>오늘</Button>
              <Button variant="secondary" size="sm" onClick={() => setDate(addDays(today, 1))}>내일</Button>
            </>
          ) : (
            <>
              <Button variant="secondary" size="sm" onClick={() => setDate(addDays(date, -step))}>이전</Button>
              <Button variant="secondary" size="sm" onClick={() => setDate(today)}>오늘</Button>
              <Button variant="secondary" size="sm" onClick={() => setDate(addDays(date, step))}>다음</Button>
            </>
          )}
          <TextField label="날짜" type="date" value={date} onChange={(d) => d && setDate(d)} />
        </div>
        <SegmentedControl<View> label="보기" options={[{ value: "DAY", label: "일간" }, { value: "WEEK", label: "주간" }]}
          value={view} onChange={setView} />
        {!grooming && (
          <SegmentedControl<ServiceFilter> label="서비스"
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
          {/* 30분 칸마다 한 줄, 그 칸에 시작하는 예약을 둔다 (POL-RSV-005) */}
          <ol className={styles.slots}>
            {/* 지금 설정의 칸에 더해, 영업시간을 바꾸기 전에 잡혀 지금 칸 밖에서 시작하는 예약도 그 시각 줄로 보인다
                (이미 잡힌 예약은 그대로, POL-RSV-006 · 007, PR #481 · #487 리뷰). 빈 칸 버튼은 지금 예약할 수 있는 칸에만 */}
            {daySlots(slotStarts(settings, SLOT_MINUTES), days.get(date) ?? []).map((slot) => {
              const here = (days.get(date) ?? []).filter((r) => r.startTime === slot);
              return (
                <li key={slot} className={styles.slot}>
                  <span className={styles.slotTime}>{slot}</span>
                  <div className={styles.slotBlocks}>
                    {here.map(block)}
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

      {view === "WEEK" && (
        <section className={styles.week} aria-label="주간 예약">
          {weekDays(date).map((d) => (
            <div key={d} className={`${styles.card} ${d === today ? styles.todayCol : ""}`}>
              <h2 className={styles.dayTitle}>
                <button type="button" className={styles.dayLink} onClick={() => { setDate(d); setView("DAY"); }}>{dayLabel(d)}</button>
              </h2>
              <div className={styles.slotBlocks}>
                {(days.get(d) ?? []).map(block)}
                {loaded && (days.get(d) ?? []).length === 0 && <p className={styles.empty}>{EMPTY_DAY}</p>}
              </div>
            </div>
          ))}
        </section>
      )}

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
