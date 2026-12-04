"use client";

import { useState, type KeyboardEvent, type ReactNode } from "react";
import styles from "@/features/admin/rules/AdminForm.module.css";
import { OptionSettings } from "@/features/admin/rules/OptionSettings";
import { ReservationSettingsForm } from "@/features/admin/rules/ReservationSettingsForm";
import { ThresholdSettings } from "@/features/admin/rules/ThresholdSettings";
import { useLeaveConfirm } from "@/lib/hooks/useLeaveConfirm";

type Tab = "threshold" | "reservation" | "option";
const TABS: { value: Tab; label: string }[] = [
  { value: "threshold", label: "기준값" },
  { value: "reservation", label: "예약 설정" },
  { value: "option", label: "선택지" },
];
const KEY_STEP: Record<string, number | undefined> = { ArrowRight: 1, ArrowLeft: -1 };

// B-03 기준값 · 선택지 (FR-ADM-004 · 005). 기준값은 #175, 선택지는 #182, 예약 설정은 #439 (FR-RSV-008). 관리자만 (admin/layout.tsx, 서버도 막는다 NFR-SEC-002).
// 세 부분을 탭으로 나눈다 (#547, 설계 결정). 안 고른 탭은 숨기기만 해서 입력이 남는다.
// 세 부분의 저장 안 한 입력을 모아 나가기 확인 창을 하나만 띄운다 (PR #256 리뷰).
export default function SettingsPage() {
  const [tab, setTab] = useState<Tab>("threshold");
  const [thresholdDirty, setThresholdDirty] = useState(false);
  const [optionDirty, setOptionDirty] = useState(false);
  const [reservationDirty, setReservationDirty] = useState(false);
  const { leaveDialog } = useLeaveConfirm(thresholdDirty || optionDirty || reservationDirty);

  // WAI-ARIA 탭: 좌우 방향키(순환) · Home · End로 옮기고 바로 고른다. 고른 탭만 Tab 키 순서에 둔다
  function move(event: KeyboardEvent<HTMLDivElement>) {
    const i = TABS.findIndex((t) => t.value === tab);
    const step = KEY_STEP[event.key];
    const next = step ? (i + step + TABS.length) % TABS.length : event.key === "Home" ? 0 : event.key === "End" ? TABS.length - 1 : -1;
    if (next < 0) return;
    event.preventDefault();
    setTab(TABS[next].value);
    event.currentTarget.querySelectorAll<HTMLButtonElement>("[role=tab]")[next]?.focus();
  }

  const panel = (value: Tab, children: ReactNode) => (
    <div role="tabpanel" id={`settings-panel-${value}`} aria-labelledby={`settings-tab-${value}`} hidden={tab !== value}>
      {children}
    </div>
  );

  return (
    <section className={styles.page}>
      {leaveDialog}
      <h1 className={styles.title}>기준값 · 선택지</h1>
      <div role="tablist" aria-label="기준값 · 선택지 탭" className={styles.tabs} onKeyDown={move}>
        {TABS.map((t) => (
          <button
            key={t.value}
            type="button"
            role="tab"
            id={`settings-tab-${t.value}`}
            aria-controls={`settings-panel-${t.value}`}
            aria-selected={t.value === tab}
            tabIndex={t.value === tab ? 0 : -1}
            className={styles.tab}
            onClick={() => setTab(t.value)}
          >
            {t.label}
          </button>
        ))}
      </div>
      {panel("threshold", <ThresholdSettings onDirtyChange={setThresholdDirty} />)}
      {panel("reservation", <ReservationSettingsForm onDirtyChange={setReservationDirty} />)}
      {panel("option", <OptionSettings onDirtyChange={setOptionDirty} />)}
    </section>
  );
}
