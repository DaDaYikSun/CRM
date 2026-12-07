"use client";

import { useCallback, useState } from "react";
import { Button } from "@/components/ui/Button";
import { Toast } from "@/components/ui/Toast";
import type { ReservationLine } from "@/lib/api/reservation";
import { ReservationScreen } from "@/features/reservation/ReservationScreen";
import type { Role } from "@/types/common";
import { GroomingPanel } from "./GroomingPanel";
import styles from "./grooming.module.css";

// S-11 미용 (FR-VIS-002, #573, 류다연 결정 2026-12-04). 모든 역할이 같은 화면이고, 미용사의 로그인 뒤 첫 화면이다 (POL-ACC-007 · 011).
// 아이 목록 · 아이 찾기 · 오늘/이번 주 탭 대신 예약관리(S-12) 시간표를 미용 모드로 보인다: 날짜 · < 오늘 > · 일간/주간, 미용 예약만 (#675).
// 미용 예약을 누르면 그 아이의 미용 정보와 [미용 기록](S-09)이 열린다. 기록하면 시간표를 다시 부른다. 예약은 여기서 만들지 않는다 (S-12).
export function GroomingScreen({ role }: { role: Role }) {
  const [picked, setPicked] = useState<ReservationLine | null>(null);
  const [reload, setReload] = useState(0);
  const [toast, setToast] = useState<string | null>(null);
  const closeToast = useCallback(() => setToast(null), []);
  const onSaved = useCallback((message: string) => {
    setToast(message);
    setReload((n) => n + 1);
  }, []);

  return (
    <div className={`${styles.schedule} ${picked ? styles.withRecord : ""}`}>
      <ReservationScreen role={role} grooming={{ onPick: setPicked, reloadKey: reload }} />
      {picked && (
        <section className={styles.record} aria-label="미용 기록">
          <div className={styles.recordHead}>
            <span className={styles.meta}>
              {picked.reservedOn} {picked.startTime}~{picked.endTime} 예약
            </span>
            <Button variant="ghost" size="sm" onClick={() => setPicked(null)}>
              닫기
            </Button>
          </div>
          {/* key: 다른 아이를 누르면 새로 만들어 이전 아이의 값 · 늦게 끝난 조회가 섞이지 않게 */}
          <GroomingPanel key={picked.petId} petId={picked.petId} role={role} onSaved={onSaved} />
        </section>
      )}
      {toast && <Toast message={toast} onClose={closeToast} />}
    </div>
  );
}
