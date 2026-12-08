"use client";

import { useEffect, useRef, useState } from "react";
import { Badge } from "@/components/ui/Badge";
import { Button } from "@/components/ui/Button";
import { Checkbox } from "@/components/ui/Checkbox";
import { ErrorState } from "@/components/ui/ErrorState";
import { Notice } from "@/components/ui/Notice";
import { SegmentedControl } from "@/components/ui/SegmentedControl";
import { Select } from "@/components/ui/Select";
import { TextField } from "@/components/ui/TextField";
import { ApiError, newIdempotencyKey, SAVE_FAILED_MESSAGE } from "@/lib/api/client";
import type { VaccineTypeOption } from "@/lib/api/customer";
import {
  cancelReservation,
  createReservation,
  getGuardianNoShowCount,
  markNoShow,
  updateReservation,
  type Groomer,
  type ReservationLine,
  type ReservationSettings,
} from "@/lib/api/reservation";
import { searchPreview, type SearchItem } from "@/lib/api/search";
import { clipChars } from "@/lib/utils/text";
import { VisitRecordModal } from "@/features/visit/VisitRecordModal";
import { availableStarts, BOOKING_MONTHS, plusMonths, SLOT_MINUTES } from "@/features/contact/reservation/reservationSlots";
import { isRepeatNoShow, needsNoShowCheck, repeatNoShowMessage } from "./noShow";
import { blockLabel, NEEDS_CHECK_LABEL, STATUS_LABEL } from "./reservationView";
import styles from "./reservation.module.css";

// 예약 모달 (#433, FR-RSV-001 · 004, POL-RSV-002 · 003 · 008 · 009 · 010 · 014). 만들기 · 보기 · 수정 · 취소 · 노쇼 · 방문 기록.
// 미용사는 보기만 한다 (버튼을 그리지 않고 서버도 403, #432). 칸 이름만 쓰고 안내 문장은 정책 4-4에 들어오면 더한다.
export type ModalMode = { kind: "create"; date: string; startTime?: string } | { kind: "view"; line: ReservationLine };

interface FormValue {
  pet: { petId: number; label: string; guardianId?: number } | null;
  serviceType: "VACCINE" | "GROOMING";
  vaccineTypeIds: number[];
  reservedOn: string;
  startTime: string;
  groomerStaffId: string; // "" = 미정
  memo: string;
}

function fromLine(l: ReservationLine): FormValue {
  return {
    pet: { petId: l.petId, label: l.petName },
    serviceType: l.serviceType,
    vaccineTypeIds: l.vaccineTypes.map((v) => v.vaccineTypeId),
    reservedOn: l.reservedOn,
    startTime: l.startTime,
    groomerStaffId: l.groomer ? String(l.groomer.staffId) : "",
    memo: l.memo ?? "",
  };
}

function errorText(e: unknown): string {
  return e instanceof ApiError && e.status >= 400 && e.status < 500 ? e.message : SAVE_FAILED_MESSAGE;
}

export function ReservationModal({
  mode,
  canWrite,
  settings,
  groomers,
  vaccineTypes,
  today,
  nowHhmm,
  onClose,
  onChanged,
}: {
  mode: ModalMode;
  canWrite: boolean;
  settings: ReservationSettings;
  groomers: Groomer[];
  vaccineTypes: VaccineTypeOption[];
  today: string;
  nowHhmm: string;
  onClose: () => void;
  /** notice: 닫은 뒤 알릴 문구 (409 IDEMPOTENCY_BODY_CHANGED 때 서버 문구, 정책 4-2) */
  onChanged: (notice?: string) => void;
}) {
  const dialog = useRef<HTMLDialogElement>(null);
  const [editing, setEditing] = useState(mode.kind === "create");
  const [value, setValue] = useState<FormValue>(
    mode.kind === "create"
      ? { pet: null, serviceType: "VACCINE", vaccineTypeIds: [], reservedOn: mode.date,
          // 빈 칸에서 연 시각도 기본 구분(접종)의 걸리는 시간으로 다시 본다: 안 맞으면 비워 고르게 한다 (PR #465 · #466 CodeRabbit 리뷰)
          startTime: mode.startTime && availableStarts(mode.date, today, nowHhmm, settings, settings.vaccineMinutes).includes(mode.startTime) ? mode.startTime : "", groomerStaffId: "", memo: "" }
      : fromLine(mode.line),
  );
  const [query, setQuery] = useState("");
  const [found, setFound] = useState<SearchItem[]>([]);
  const [searchFailed, setSearchFailed] = useState(false);
  const [searchAttempt, setSearchAttempt] = useState(0);
  // 보호자의 노쇼 수 (POL-RSV-022). 못 불러와도 예약은 그대로 할 수 있어 조용히 넘긴다: 경고만 못 보인다
  const [noShowCount, setNoShowCount] = useState<number | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  // 접종 예약의 [방문 기록] (#689): 방문 기록 모달(S-09)을 위에 연다. 저장하면 서버가 예약을 '방문함'으로 바꾼다 (POL-RSV-012)
  const [recordingVisit, setRecordingVisit] = useState(false);
  // 저장 키는 버튼마다 하나, 성공할 때까지 그대로 쓴다 (K15). 응답만 잃은 뒤 같은 버튼을 다시 누르면 서버가 처음 응답을 돌려줘
  // 성공으로 닫힌다 (취소 · 노쇼를 다시 눌러 '이미 처리된 예약'이 뜨지 않게, #635). 고쳐 다시 저장하면 서버가 409
  // IDEMPOTENCY_BODY_CHANGED를 준다: 처음 저장이 이미 됐으니 닫고 시간표를 새로 불러와 보여 준다 (#475, PR #465 · #466 CodeRabbit 리뷰)
  const keys = useRef<Partial<Record<"save" | "cancel" | "noShow", string>>>({});
  const keyOf = (action: "save" | "cancel" | "noShow") => (keys.current[action] ??= newIdempotencyKey());

  useEffect(() => {
    dialog.current?.showModal();
  }, []);

  // 아이 고르기: 위쪽 바 검색과 같은 미리보기 API (FR-SRCH-001). 무지개다리 아이는 예약할 수 없다 (POL-END-002)
  useEffect(() => {
    setSearchFailed(false);
    if (mode.kind !== "create" || query.trim() === "") {
      setFound([]);
      return;
    }
    let stale = false;
    const timer = setTimeout(() => {
      searchPreview(query.trim())
        .then((items) => !stale && setFound(items.filter((i) => i.status === "ACTIVE")))
        // 실패를 '결과 없음'으로 보이지 않는다: 오류와 [다시 시도] (POL-ERR-001, PR #466 CodeRabbit 리뷰)
        .catch(() => {
          if (stale) return;
          setFound([]);
          setSearchFailed(true);
        });
    }, 300);
    return () => {
      stale = true;
      clearTimeout(timer);
    };
  }, [query, mode.kind, searchAttempt]);

  const guardianId = mode.kind === "create" ? value.pet?.guardianId : undefined;
  useEffect(() => {
    setNoShowCount(null);
    if (guardianId === undefined) return;
    let stale = false;
    getGuardianNoShowCount(guardianId)
      .then((r) => !stale && setNoShowCount(r.count))
      .catch(() => undefined);
    return () => {
      stale = true;
    };
  }, [guardianId]);

  const set = (patch: Partial<FormValue>) => setValue((v) => ({ ...v, ...patch }));
  // 미용은 털 유형마다 걸리는 시간이 달라 끝 시각 검사는 서버가 한다 (POL-RSV-006). 여기는 한 칸이 들어가는 시각만
  // 미용은 털 유형을 여기서 모르니 가장 짧은 미용 시간으로 거른다. 정확한 끝은 서버가 본다 (POL-RSV-006, PR #487 리뷰)
  const minutes =
    value.serviceType === "VACCINE"
      ? settings.vaccineMinutes
      : Math.min(...Object.values(settings.groomMinutes), Number.MAX_SAFE_INTEGER) || SLOT_MINUTES;
  const starts = value.reservedOn ? availableStarts(value.reservedOn, today, nowHhmm, settings, minutes) : [];
  // 고칠 때 지금 시각은 지났어도 목록에 남긴다 (그대로 저장하면 서버가 판단)
  const timeOptions = value.startTime && !starts.includes(value.startTime) ? [value.startTime, ...starts] : starts;
  const canSave =
    value.pet !== null &&
    value.reservedOn !== "" &&
    value.startTime !== "" &&
    (value.serviceType === "GROOMING" || value.vaccineTypeIds.length > 0) &&
    !busy;

  async function run(action: () => Promise<unknown>) {
    setBusy(true);
    setError(null);
    try {
      await action();
      onChanged();
    } catch (e) {
      if (e instanceof ApiError && e.code === "IDEMPOTENCY_BODY_CHANGED") {
        onChanged(e.message); // 정책 4-2 '같은 저장을 고쳐 다시 보냄' (#507)
        return;
      }
      setError(errorText(e));
    } finally {
      setBusy(false);
    }
  }

  function save() {
    if (!value.pet) return;
    const input = {
      petId: value.pet.petId,
      serviceType: value.serviceType,
      reservedOn: value.reservedOn,
      startTime: value.startTime,
      groomerStaffId: value.serviceType === "GROOMING" && value.groomerStaffId !== "" ? Number(value.groomerStaffId) : null,
      vaccineTypeIds: value.serviceType === "VACCINE" ? value.vaccineTypeIds : [],
      memo: value.memo.trim() || null,
    };
    const key = keyOf("save");
    if (mode.kind === "view") {
      void run(() => updateReservation(mode.line.reservationId, input, key));
      return;
    }
    void run(() => createReservation(input, key));
  }

  const line = mode.kind === "view" ? mode.line : null;
  const title = mode.kind === "create" ? "예약 만들기" : blockLabel(mode.line);

  return (
    <>
    <dialog ref={dialog} className={styles.dialog} aria-labelledby="reservation-title" onCancel={(e) => {
      e.preventDefault();
      if (!busy) onClose();
    }}>
      <div className={styles.form}>
        <h2 id="reservation-title" className={styles.dialogTitle}>{title}</h2>
        {error && <Notice tone="danger">{error}</Notice>}
        {editing && isRepeatNoShow(noShowCount) && <Notice tone="warning">{repeatNoShowMessage(noShowCount)}</Notice>}

        {line && !editing && (
          <>
            <dl className={styles.detail}>
              <dt>상태</dt>
              <dd>
                <Badge tone={line.status === "BOOKED" ? "brand" : "neutral"}>{STATUS_LABEL[line.status]}</Badge>{" "}
                {needsNoShowCheck(line, today, nowHhmm) && <Badge tone="warning">{NEEDS_CHECK_LABEL}</Badge>}
              </dd>
              <dt>시간</dt>
              <dd>{line.reservedOn} {line.startTime}~{line.endTime}</dd>
              {line.guardianName && (
                <>
                  <dt>보호자</dt>
                  <dd>{line.guardianName} · {line.phoneLast4}</dd>
                </>
              )}
              {!line.guardianName && (
                <>
                  <dt>번호</dt>
                  <dd>{line.phoneLast4}</dd>
                </>
              )}
              {line.serviceType === "GROOMING" && (
                <>
                  <dt>담당 미용사</dt>
                  <dd>{line.groomer?.name ?? "미정"}</dd>
                </>
              )}
              {line.memo && (
                <>
                  <dt>예약 메모</dt>
                  <dd>{line.memo}</dd>
                </>
              )}
            </dl>
            <div className={styles.actions}>
              {canWrite && line.status === "BOOKED" && (
                <>
                  <Button variant="secondary" size="sm" disabled={busy} onClick={() => setEditing(true)}>수정</Button>
                  <Button variant="secondary" size="sm" loading={busy} onClick={() => void run(() => cancelReservation(line.reservationId, keyOf("cancel")))}>
                    예약 취소
                  </Button>
                  {/* 예약 날짜가 오늘이거나 지난 접종 예약만: 방문 날짜는 미래일 수 없고, 예약과 같은 날이어야 이어진다 (POL-RSV-012) */}
                  {line.serviceType === "VACCINE" && line.reservedOn <= today && (
                    <Button variant="secondary" size="sm" disabled={busy} onClick={() => setRecordingVisit(true)}>
                      방문 기록
                    </Button>
                  )}
                  {/* 시작 + 30분이 지나 '확인 필요'일 때만 노쇼 (서버도 그 전에는 400, POL-RSV-010, PR #461 리뷰) */}
                  {needsNoShowCheck(line, today, nowHhmm) && (
                    <Button variant="danger" size="sm" loading={busy} onClick={() => void run(() => markNoShow(line.reservationId, keyOf("noShow")))}>
                      노쇼
                    </Button>
                  )}
                </>
              )}
              <Button variant="ghost" size="sm" disabled={busy} onClick={onClose}>닫기</Button>
            </div>
          </>
        )}

        {editing && (
          <form className={styles.form} onSubmit={(e) => {
            e.preventDefault();
            save();
          }}>
            {mode.kind === "create" ? (
              <div className={styles.petPicker}>
                {value.pet ? (
                  <p className={styles.picked}>
                    {value.pet.label}{" "}
                    <Button variant="ghost" size="sm" type="button" onClick={() => set({ pet: null })}>다시 고르기</Button>
                  </p>
                ) : (
                  <>
                    <TextField label="아이" value={query} onChange={setQuery} />
                    {searchFailed && <ErrorState onRetry={() => setSearchAttempt((n) => n + 1)} />}
                    {found.length > 0 && (
                      <ul className={styles.found}>
                        {found.map((i) => (
                          <li key={i.petId}>
                            <button type="button" className={styles.foundItem}
                              onClick={() => set({ pet: { petId: i.petId, label: `${i.petName} (${i.guardianName} · ${i.phoneLast4})`, guardianId: i.guardianId } })}>
                              {i.petName} · {i.breedName} · {i.guardianName} {i.phoneLast4}
                            </button>
                          </li>
                        ))}
                      </ul>
                    )}
                  </>
                )}
                <SegmentedControl<"VACCINE" | "GROOMING">
                  label="구분"
                  options={[{ value: "VACCINE", label: "접종" }, { value: "GROOMING", label: "미용" }]}
                  value={value.serviceType}
                  onChange={(serviceType) => set({ serviceType, startTime: "" })}
                />
              </div>
            ) : (
              <p className={styles.picked}>{value.pet?.label} · {value.serviceType === "VACCINE" ? "접종" : "미용"}</p>
            )}

            {value.serviceType === "VACCINE" && (
              <fieldset className={styles.types}>
                <legend>접종 종류</legend>
                {vaccineTypes.map((t) => (
                  <Checkbox key={t.vaccineTypeId} label={t.name} checked={value.vaccineTypeIds.includes(t.vaccineTypeId)}
                    onChange={(on) => set({
                      vaccineTypeIds: on
                        ? [...value.vaccineTypeIds, t.vaccineTypeId]
                        : value.vaccineTypeIds.filter((id) => id !== t.vaccineTypeId),
                    })} disabled={busy} />
                ))}
              </fieldset>
            )}

            <div className={styles.grid}>
              <TextField label="예약 날짜" type="date" required min={line && value.reservedOn === line.reservedOn ? undefined : today} max={plusMonths(today, BOOKING_MONTHS)}
                value={value.reservedOn} onChange={(reservedOn) => set({ reservedOn, startTime: "" })} disabled={busy} />
              <Select label="예약 시간" required placeholder="선택" options={timeOptions.map((s) => ({ value: s, label: s }))}
                value={value.startTime} onChange={(startTime) => set({ startTime })} disabled={busy || timeOptions.length === 0} />
              {value.serviceType === "GROOMING" && (
                <Select label="담당 미용사" options={[{ value: "", label: "미정" }, ...groomers.map((g) => ({ value: String(g.staffId), label: g.name }))]}
                  value={value.groomerStaffId} onChange={(groomerStaffId) => set({ groomerStaffId })} disabled={busy} />
              )}
            </div>
            <TextField label="예약 메모" value={value.memo} onChange={(memo) => set({ memo: clipChars(value.memo, memo, 200) })} disabled={busy} />

            <div className={styles.actions}>
              <Button type="submit" loading={busy} disabled={!canSave}>저장</Button>
              <Button variant="ghost" type="button" disabled={busy}
                onClick={() => {
                  if (mode.kind !== "view") return onClose();
                  // 고치기를 취소하면 고친 값도 버린다: 다시 [고치기]를 눌렀을 때 남아 함께 저장되지 않게 (PR #487 리뷰)
                  setValue(fromLine(mode.line));
                  setEditing(false);
                }}>취소</Button>
            </div>
          </form>
        )}
      </div>
    </dialog>
    {/* dialog 밖에 그린다: 안에 두면 방문 모달의 Esc(cancel)가 React 트리로 올라와 예약 모달까지 닫는다 */}
    {line && recordingVisit && (
      <VisitRecordModal
        petId={line.petId}
        petName={line.petName}
        initialService="VACCINE"
        groomer={false}
        initialVaccineTypeId={line.vaccineTypes[0]?.vaccineTypeId}
        initialVisitDate={line.reservedOn}
        onSaved={(message) => onChanged(message)}
        onClose={() => setRecordingVisit(false)}
      />
    )}
    </>
  );
}
