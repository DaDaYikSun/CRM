"use client";

import { useEffect, useState } from "react";
import { Badge } from "@/components/ui/Badge";
import { Button } from "@/components/ui/Button";
import { ErrorState } from "@/components/ui/ErrorState";
import { SegmentedControl } from "@/components/ui/SegmentedControl";
import { Select } from "@/components/ui/Select";
import { TextField } from "@/components/ui/TextField";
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
import { nowKstHhmm, slotStarts, SLOT_MINUTES } from "@/features/contact/reservation/reservationSlots";
import { needsNoShowCheck } from "./noShow";
import { ReservationModal, type ModalMode } from "./ReservationModal";
import { blockLabel, byDay, dayLabel, NEEDS_CHECK_LABEL, STATUS_LABEL, weekDays, weekOf, type ServiceFilter } from "./reservationView";
import styles from "./reservation.module.css";

// 예약 탭 시간표 (#433, FR-RSV-001 · 002, POL-RSV-002 · 003 · 005 · 009 · 010 · 015). 일간 · 주간, 전체 · 접종 · 미용 · 접종 종류 필터.
// 만들기 · 고치기 · 취소 · 노쇼는 데스크 · 관리자만 (서버도 403). 미용사는 보기만 하고 서버가 칸을 가린다 (#432).
// 화면 이름 · 칸 이름만 쓰고, 안내 문장은 화면 설계 뒤 정책 4-4에 들어오면 더한다 (정책 2-10 머리).
type View = "DAY" | "WEEK";

export function ReservationScreen({ role }: { role: Role }) {
  const canWrite = role === "ADMIN" || role === "DESK";
  const today = todayKst();
  const [date, setDate] = useState(today);
  const [view, setView] = useState<View>("DAY");
  const [filter, setFilter] = useState<ServiceFilter>("ALL");
  const [vaccineTypeId, setVaccineTypeId] = useState("");
  const [reload, setReload] = useState(0);
  const [modal, setModal] = useState<ModalMode | null>(null);
  const [settings, setSettings] = useState<ReservationSettings | null>(null);
  const [groomers, setGroomers] = useState<Groomer[]>([]);
  const [vaccineTypes, setVaccineTypes] = useState<VaccineTypeOption[]>([]);

  useEffect(() => {
    fetchReservationSettings().then(setSettings).catch(() => setSettings(null));
    fetchGroomers().then(setGroomers).catch(() => setGroomers([]));
    fetchVaccineTypes().then(setVaccineTypes).catch(() => setVaccineTypes([]));
  }, []);

  const range = view === "DAY" ? { start: date, end: date } : weekOf(date);
  const service = filter === "ALL" ? undefined : filter;
  const typeId = filter === "VACCINE" && vaccineTypeId ? Number(vaccineTypeId) : undefined;
  const lines = useQueryWithRetry(
    () => getReservations(range.start, range.end, service, typeId),
    [range.start, range.end, service, typeId, reload],
  );
  const nowHhmm = nowKstHhmm();
  const days = byDay(lines.data ?? []);
  const step = view === "DAY" ? 1 : 7;

  function block(r: ReservationLine) {
    const inactive = r.status !== "BOOKED" && r.status !== "VISITED";
    return (
      <button key={r.reservationId} type="button" onClick={() => setModal({ kind: "view", line: r })}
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
        <h1 className={styles.title}>예약관리</h1>
        {canWrite && settings && (
          <Button onClick={() => setModal({ kind: "create", date })}>예약 만들기</Button>
        )}
      </div>

      <div className={styles.toolbar}>
        <div className={styles.dateNav}>
          <Button variant="secondary" size="sm" onClick={() => setDate(addDays(date, -step))}>이전</Button>
          <Button variant="secondary" size="sm" onClick={() => setDate(today)}>오늘</Button>
          <Button variant="secondary" size="sm" onClick={() => setDate(addDays(date, step))}>다음</Button>
          <TextField label="날짜" type="date" value={date} onChange={(d) => d && setDate(d)} />
        </div>
        <SegmentedControl<View> label="보기" options={[{ value: "DAY", label: "일간" }, { value: "WEEK", label: "주간" }]}
          value={view} onChange={setView} />
        <SegmentedControl<ServiceFilter> label="서비스"
          options={[{ value: "ALL", label: "전체" }, { value: "VACCINE", label: "접종" }, { value: "GROOMING", label: "미용" }]}
          value={filter} onChange={setFilter} />
        {filter === "VACCINE" && (
          <Select label="접종 종류" options={[{ value: "", label: "전체" }, ...vaccineTypes.map((t) => ({ value: String(t.vaccineTypeId), label: t.name }))]}
            value={vaccineTypeId} onChange={setVaccineTypeId} />
        )}
      </div>

      {lines.failure && <ErrorState message={lines.failure.message} onRetry={lines.failure.retry ? lines.retry : undefined} />}

      {view === "DAY" && settings && (
        <section className={styles.card} aria-label={`${dayLabel(date)} 시간표`}>
          <h2 className={styles.dayTitle}>{dayLabel(date)}</h2>
          {/* 30분 칸마다 한 줄, 그 칸에 시작하는 예약을 둔다 (POL-RSV-005) */}
          <ol className={styles.slots}>
            {slotStarts(settings, SLOT_MINUTES).map((slot) => {
              const here = (days.get(date) ?? []).filter((r) => r.startTime === slot);
              return (
                <li key={slot} className={styles.slot}>
                  <span className={styles.slotTime}>{slot}</span>
                  <div className={styles.slotBlocks}>{here.map(block)}</div>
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
                {(days.get(d) ?? []).length === 0 && <p className={styles.empty}>-</p>}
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
          onChanged={() => {
            setModal(null);
            setReload((n) => n + 1);
          }}
        />
      )}
    </div>
  );
}
