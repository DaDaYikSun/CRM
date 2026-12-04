"use client";

import Link from "next/link";
import { useState } from "react";
import { Badge } from "@/components/ui/Badge";
import { CautionTag } from "@/components/ui/CautionTag";
import type { TargetItem, TargetLine } from "@/lib/api/target";
import { elapsedLabel, itemLabel, scheduleState, stateBadge } from "./scheduleState";
import { METHOD_LABEL, processedDetail, tagText } from "./lineInfo";
import styles from "./target.module.css";

// CMP-U05 TargetRow (컴포넌트 설계 3-2): 연락 대상 목록의 보호자 단위 한 줄 (POL-TGT-011).
// 번호는 뒤 4자리만 (NFR-SEC-003). 접종은 아이마다 가장 가까운 하나 + 펼치면 나머지 (FR-TGT-002).
// 줄마다 선호 연락 방법 · 주의 태그 · 다음 연락 예정일을 보이고, 오늘 결과를 남긴 줄은 '완료됨 · 결과 · 직원'으로
// 바뀌어 아래로 내려간다 (FR-TGT-004, POL-TGT-010, SCR-S03-02, #173). 순서는 서버가 정한다.
export interface TargetRowProps {
  line: TargetLine;
  today: string;
  selected: boolean;
  /** 고르면 이 줄 바로 아래에 펼쳐지는 연락 패널의 id (#535) */
  panelId: string;
  onClick: () => void;
}

function ScheduleChip({ item, today }: { item: TargetItem; today: string }) {
  const state = scheduleState(item, today);
  const badge = stateBadge(item, state);
  const tone = state === "missed" ? "danger" : state === "late" ? "warning" : state === "today" ? "brand" : "neutral";
  // 상태마다 칩 테두리 · 바탕을 캔버스처럼 바꾼다 (누락 빨강 · 예정 지남 노랑 · 오늘 파랑, #394)
  const stateClass = state === "normal" ? "" : styles[state];
  const elapsed = elapsedLabel(item, today);
  return (
    <span className={`${styles.chip} ${stateClass}`}>
      <span>{itemLabel(item)}</span>
      <span className={styles.due}>{item.dueDate}</span>
      {badge && <Badge tone={tone}>{badge}</Badge>}
      {elapsed && <span className={styles.due}>{elapsed}</span>}
    </span>
  );
}

export function TargetRow({ line, today, selected, panelId, onClick }: TargetRowProps) {
  const [open, setOpen] = useState(false);
  const more = line.pets.reduce((n, p) => n + p.moreItems.length, 0);
  const chipsId = `target-row-${line.guardianId}-items`;
  const metaId = `target-row-${line.guardianId}-meta`;
  const bodyId = `target-row-${line.guardianId}-body`;
  const processed = line.processedToday;
  const detail = processed ? processedDetail(processed) : "";
  // 줄 선택 버튼과 펼치기 버튼을 형제로 둔다 (버튼 안에 버튼을 넣지 않음, PR #196 CodeRabbit 리뷰).
  // 버튼 안에 링크를 넣을 수 없어 줄 선택 버튼은 줄 전체를 덮는 투명 버튼으로 두고,
  // 보호자 · 아이 이름 링크(S-06 · S-07)만 그 위에서 눌리게 한다 (#564).
  return (
    <div className={`${styles.row} ${processed ? styles.processed : ""} ${selected ? styles.selected : ""}`}>
      <button
        type="button"
        className={styles.rowHit}
        aria-label={`${line.guardianName} ${line.phoneLast4}`}
        // 버튼 밖으로 나온 선호 연락 · 완료됨 · 태그 · 예정 · 다음 연락 예정일을 예전처럼 함께 읽힌다 (PR #565 리뷰)
        aria-describedby={line.preferredContact ? `${metaId} ${bodyId}` : bodyId}
        aria-expanded={selected}
        aria-controls={selected ? panelId : undefined}
        onClick={onClick}
      />
      <div className={`${styles.rowMain} ${styles.passThrough}`}>
        <span className={styles.guardian}>
          <Link href={`/guardians/${line.guardianId}`} className={styles.nameLink}>
            <strong>{line.guardianName}</strong>
          </Link>
          <span className={styles.phone}>{line.phoneLast4}</span>
          {line.preferredContact && (
            <span id={metaId} className={styles.meta}>선호 연락 {METHOD_LABEL[line.preferredContact]}</span>
          )}
        </span>
        <span id={bodyId} className={styles.body}>
          {(processed || line.tags.length > 0) && (
            <span className={styles.lineTags}>
              {processed && <Badge tone="success">완료됨</Badge>}
              {processed && detail && <span className={styles.meta}>{detail}</span>}
              {line.tags.map((t) => (
                <CautionTag key={t} label={tagText(t, line.contactTimeNote)} severe={t === "NO_CONTACT"} />
              ))}
            </span>
          )}
          <span id={chipsId} className={styles.pets}>
            {line.pets.map((pet) => (
              <span key={pet.petId} className={`${styles.pet} ${styles.petWithItems}`}>
                <Link href={`/pets/${pet.petId}`} className={`${styles.petName} ${styles.nameLink}`}>{pet.name}</Link>
                {/* 칩은 이름 옆 칸 안에서만 줄바꿈해, 펼친 칩도 이름 아래로 가지 않고 첫 칩과 왼쪽을 맞춘다 (#590) */}
                <span className={styles.petItems}>
                  {pet.items.map((it) => (
                    <ScheduleChip key={it.scheduleId} item={it} today={today} />
                  ))}
                  {open && pet.moreItems.map((it) => <ScheduleChip key={it.scheduleId} item={it} today={today} />)}
                </span>
              </span>
            ))}
          </span>
          {line.nextContactDate && (
            <span className={styles.meta}>다음 연락 예정일 {line.nextContactDate}</span>
          )}
        </span>
      </div>
      {more > 0 && (
        <button
          type="button"
          className={styles.more}
          aria-expanded={open}
          aria-controls={chipsId}
          // 화면 글자(+N · −)를 이름 앞에 그대로 두고 누구의 무엇인지 덧붙인다 (WCAG 2.5.3) [제안: 문구는 정책에 없음]
          aria-label={open ? `− ${line.guardianName} 접종 접기` : `+${more} ${line.guardianName} 접종 펼치기`}
          onClick={() => setOpen(!open)}
        >
          {open ? "−" : `+${more}`}
        </button>
      )}
    </div>
  );
}
