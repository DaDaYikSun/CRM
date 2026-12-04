"use client";

import { useEffect, useState, type FormEvent } from "react";
import { Button } from "@/components/ui/Button";
import { Checkbox } from "@/components/ui/Checkbox";
import { ErrorState } from "@/components/ui/ErrorState";
import { Notice } from "@/components/ui/Notice";
import { Select } from "@/components/ui/Select";
import { TextField } from "@/components/ui/TextField";
import { Toast } from "@/components/ui/Toast";
import { fetchCoatTypes, type CoatTypeOption } from "@/lib/api/customer";
import { fetchRawReservationSettings, saveReservationSettings, type RawSettings } from "@/lib/api/reservation";
import { useQueryWithRetry } from "@/lib/hooks/useQueryWithRetry";
import { useSave } from "@/lib/hooks/useSave";
import { isInvalid, RULE_COPY, toInt } from "./ruleForm";
import styles from "./AdminForm.module.css";

// B-03 예약 설정 (#439, FR-RSV-008, POL-RSV-004 · 006 · 007). 영업시간 · 쉬는 요일 · 걸리는 시간 · 접종 한 칸 수.
// 바꿔도 이미 잡힌 예약은 그대로다 (서버가 저장된 시각을 쓴다). 칸 아래 안내는 정책 4-4, 저장 알림은 4-2 (#507).
const WEEKDAYS: { code: string; label: string }[] = [
  { code: "MON", label: "월" },
  { code: "TUE", label: "화" },
  { code: "WED", label: "수" },
  { code: "THU", label: "목" },
  { code: "FRI", label: "금" },
  { code: "SAT", label: "토" },
  { code: "SUN", label: "일" },
];
const COAT_CODES = ["SHORT", "MEDIUM", "LONG", "CURLY"];
/** 30분 칸 시작 시각만 고른다 (POL-RSV-005) */
const TIMES = Array.from({ length: 48 }, (_, i) => `${String(Math.floor(i / 2)).padStart(2, "0")}:${i % 2 ? "30" : "00"}`);

interface Form {
  openTime: string;
  closeTime: string;
  closed: string[];
  vaccineMinutes: string;
  groom: Record<string, string>;
  vaccinePerSlot: string;
}

function toForm(s: RawSettings): Form {
  return {
    openTime: s.openTime,
    closeTime: s.closeTime,
    closed: s.closedWeekdays,
    vaccineMinutes: String(s.vaccineMinutes),
    groom: Object.fromEntries(COAT_CODES.map((c) => [c, String(s.groomMinutes[c] ?? "")])),
    vaccinePerSlot: String(s.vaccinePerSlot),
  };
}

export function ReservationSettingsForm({ onDirtyChange }: { onDirtyChange: (dirty: boolean) => void }) {
  const { data, failure, loading, retry } = useQueryWithRetry(
    () => Promise.all([fetchRawReservationSettings(), fetchCoatTypes()]),
    [],
  );
  const [form, setForm] = useState<Form | null>(null);
  const [touched, setTouched] = useState(false);
  const [toast, setToast] = useState<string | null>(null);
  const { save, saving, failure: saveFailure, clearFailure } = useSave();
  const saved = data ? toForm(data[0]) : null;
  const coats: CoatTypeOption[] = data?.[1] ?? [];

  useEffect(() => {
    if (!data) return;
    setForm(toForm(data[0]));
    setTouched(false);
  }, [data]);

  const dirty = form !== null && saved !== null && JSON.stringify(form) !== JSON.stringify(saved);
  useEffect(() => onDirtyChange(dirty), [dirty, onDirtyChange]);

  if (failure && !data) {
    // 저장은 끝났으니 다시 불러오기가 실패해도 저장 알림은 남긴다 (PR #508 CodeRabbit 리뷰)
    return (
      <>
        <ErrorState message={failure.message} onRetry={failure.retry ? retry : undefined} retrying={loading} />
        {toast && <Toast message={toast} onClose={() => setToast(null)} />}
      </>
    );
  }
  if (!form) return null;

  const set = (patch: Partial<Form>) => {
    clearFailure(); // 고친 칸에 이전 서버 오류가 남지 않게 (PR #487 CodeRabbit 리뷰)
    setForm({ ...form, ...patch });
  };
  // 서버가 칸마다 돌려준 오류(30분 단위 · 여는 시각 < 닫는 시각 등)를 그 칸에 보인다. 칸을 고쳐 다시 저장하면 사라진다 (PR #487 CodeRabbit 리뷰)
  const serverError = (field: string) => saveFailure?.fields.find((f) => f.field === field)?.message;
  const numberError = (text: string, field: string) => (touched && isInvalid(text) ? RULE_COPY.invalid : undefined) ?? serverError(field);
  const anyInvalid =
    [form.vaccineMinutes, form.vaccinePerSlot, ...COAT_CODES.map((c) => form.groom[c])].some((t) => isInvalid(t)) ||
    form.openTime === "" ||
    form.closeTime === "";

  async function submit(event: FormEvent) {
    event.preventDefault();
    setTouched(true);
    if (!form || anyInvalid) return;
    const input: RawSettings = {
      openTime: form.openTime,
      closeTime: form.closeTime,
      closedWeekdays: form.closed,
      vaccineMinutes: toInt(form.vaccineMinutes) as number,
      groomMinutes: Object.fromEntries(COAT_CODES.map((c) => [c, toInt(form.groom[c]) as number])),
      vaccinePerSlot: toInt(form.vaccinePerSlot) as number,
    };
    // 그 밖의 검사(여는 시각 < 닫는 시각, 30분 단위, 매일 쉬지 않음)는 서버가 하고 칸 오류로 돌려준다
    const result = await save((key) => saveReservationSettings(input, { idempotencyKey: key }), input);
    // 다시 불러오는 동안은 칸을 잠근다(loading): 그사이 입력이 불러온 값에 덮여 사라지지 않게 (PR #487 CodeRabbit 리뷰)
    if (result) {
      setToast(RULE_COPY.reservationSaved);
      retry();
    }
  }

  return (
    <form className={`${styles.section} ${styles.panel}`} onSubmit={(e) => void submit(e)} noValidate>
      <h2 className={styles.sectionTitle}>예약 설정</h2>
      {saveFailure && <Notice tone="danger">{saveFailure.message}</Notice>}
      <div className={`${styles.card} ${styles.fields}`}>
        <Select label="예약 여는 시각" required options={TIMES.map((t) => ({ value: t, label: t }))} value={form.openTime}
          onChange={(openTime) => set({ openTime })} disabled={saving || loading} error={serverError("openTime")} />
        <Select label="예약 닫는 시각" required options={TIMES.map((t) => ({ value: t, label: t }))} value={form.closeTime}
          onChange={(closeTime) => set({ closeTime })} disabled={saving || loading} error={serverError("closeTime")} />
        <fieldset className={styles.weekdays} aria-describedby={serverError("closedWeekdays") ? "closed-weekdays-error" : undefined}>
          <legend>쉬는 요일</legend>
          {WEEKDAYS.map((d) => (
            <Checkbox key={d.code} label={d.label} checked={form.closed.includes(d.code)} disabled={saving || loading}
              onChange={(on) => set({ closed: on ? [...form.closed, d.code] : form.closed.filter((c) => c !== d.code) })} />
          ))}
          {serverError("closedWeekdays") && <div id="closed-weekdays-error"><Notice tone="danger">{serverError("closedWeekdays")}</Notice></div>}
        </fieldset>
        <TextField label="접종 걸리는 시간(분)" type="number" min={30} required value={form.vaccineMinutes}
          onChange={(vaccineMinutes) => set({ vaccineMinutes })} disabled={saving || loading} error={numberError(form.vaccineMinutes, "vaccineMinutes")} />
        {COAT_CODES.map((c) => (
          <TextField key={c} label={`미용 걸리는 시간(분): ${coats.find((t) => t.code === c)?.name ?? c}`} type="number"
            min={30} required value={form.groom[c]}
            onChange={(v) => set({ groom: { ...form.groom, [c]: v } })} disabled={saving || loading} error={numberError(form.groom[c], `groomMinutes.${c}`)} />
        ))}
        <TextField label="접종 한 칸(30분) 예약 수" type="number" min={1} required value={form.vaccinePerSlot}
          onChange={(vaccinePerSlot) => set({ vaccinePerSlot })} disabled={saving || loading} error={numberError(form.vaccinePerSlot, "vaccinePerSlot")} />
      </div>
      <p className={styles.guide}>{RULE_COPY.reservationGuide}</p>
      <div className={styles.footer}>
        <Button type="submit" loading={saving} disabled={!dirty}>
          예약 설정 저장
        </Button>
      </div>
      {toast && <Toast message={toast} onClose={() => setToast(null)} />}
    </form>
  );
}
