"use client";

import { Select } from "@/components/ui/Select";
import { TextField } from "@/components/ui/TextField";
import type { Groomer, ReservationSettings } from "@/lib/api/reservation";
import type { BookedGroup, ReservationInput } from "./reservationDrafts";
import { availableStarts, BOOKING_MONTHS, plusMonths, SLOT_MINUTES } from "./reservationSlots";
import styles from "../contact.module.css";

// 연락 패널 '예약함' 아래 예약 칸 (#434, POL-RSV-011). 아이 × 서비스마다 하나.
// 칸 아래 안내(정책 4-4 S-04 예약 칸 아래)는 예약 칸이 여러 개여도 한 번만 보이게 ContactPanel이 그린다 (#507).
// 미용 걸리는 시간은 털 유형마다 달라(POL-RSV-006) 끝 시각 검사는 서버가 한다. 여기서는 한 칸(30분)이 들어가는 시각만 보인다.
export function ReservationFields({
  group,
  settings,
  groomers,
  today,
  nowHhmm,
  value,
  onChange,
  disabled,
}: {
  group: BookedGroup;
  settings: ReservationSettings;
  groomers: Groomer[];
  today: string;
  nowHhmm: string;
  value: ReservationInput;
  onChange: (next: ReservationInput) => void;
  disabled?: boolean;
}) {
  const service = group.serviceType === "VACCINE" ? "접종" : "미용";
  // 미용은 털 유형을 여기서 모르니 가장 짧은 미용 시간으로 거른다: 닫는 시각을 넘겨 끝나는 시작은 빼고, 정확한 끝은 서버가 본다
  // (POL-RSV-004 · 006, PR #487 CodeRabbit 리뷰)
  const minutes =
    group.serviceType === "VACCINE"
      ? settings.vaccineMinutes
      : Math.min(...Object.values(settings.groomMinutes), Number.MAX_SAFE_INTEGER) || SLOT_MINUTES;
  const starts = value.reservedOn ? availableStarts(value.reservedOn, today, nowHhmm, settings, minutes) : [];
  return (
    <fieldset className={styles.reservation} disabled={disabled}>
      <legend>{`${group.petName} ${service} 예약`}</legend>
      <TextField
        label="예약 날짜"
        type="date"
        min={today}
        max={plusMonths(today, BOOKING_MONTHS)}
        value={value.reservedOn}
        // 날짜를 바꾸면 그날 고를 수 없는 시간이 남지 않게 시간을 비운다
        onChange={(reservedOn) => onChange({ ...value, reservedOn, startTime: "" })}
      />
      <Select
        label="예약 시간"
        placeholder="선택"
        options={starts.map((s) => ({ value: s, label: s }))}
        value={value.startTime}
        onChange={(startTime) => onChange({ ...value, startTime })}
        disabled={disabled || starts.length === 0}
      />
      {group.serviceType === "GROOMING" && (
        <Select
          label="담당 미용사"
          options={[{ value: "", label: "미정" }, ...groomers.map((g) => ({ value: String(g.staffId), label: g.name }))]}
          value={value.groomerStaffId}
          onChange={(groomerStaffId) => onChange({ ...value, groomerStaffId })}
          disabled={disabled}
        />
      )}
    </fieldset>
  );
}
