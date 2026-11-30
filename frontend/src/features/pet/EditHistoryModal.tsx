"use client";

import { useEffect, useRef, useState } from "react";
import { Button } from "@/components/ui/Button";
import { Notice } from "@/components/ui/Notice";
import { ApiError, LOAD_FAILED_MESSAGE } from "@/lib/api/client";
import type { TimelineLine } from "@/lib/api/pet";
import { fetchEditHistory, type EditHistoryItem } from "@/lib/api/recordEdit";
import { changedAtText, editTargetType, historyChanges, RECORD_EDIT_COPY } from "./recordEditRules";
import styles from "./recordEdit.module.css";

// S-07 수정 이력 창 (POL-DATA-007, 화면 설계 SCR-COM-15 · SCR-S07-07, #178). '수정됨'을 누르면 연다. 모든 직원이 본다.
// 미용사는 미용 기록 이력만 (서버가 접종 · 연락 이력을 403으로 막는다, POL-ACC-011). 읽기만 한다.
export function EditHistoryModal({ line, onClose }: { line: TimelineLine; onClose: () => void }) {
  const dialog = useRef<HTMLDialogElement>(null);
  const [items, setItems] = useState<EditHistoryItem[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    dialog.current?.showModal();
  }, []);

  useEffect(() => {
    let stale = false;
    setError(null);
    fetchEditHistory(editTargetType(line.kind), line.id)
      .then((r) => {
        if (!stale) setItems(r);
      })
      .catch((e: unknown) => {
        if (!stale) setError(e instanceof ApiError && e.status < 500 ? e.message : LOAD_FAILED_MESSAGE);
      });
    return () => {
      stale = true;
    };
  }, [line.kind, line.id, attempt]);

  return (
    <dialog
      ref={dialog}
      className={styles.dialog}
      aria-labelledby="edit-history-title"
      onCancel={(e) => {
        e.preventDefault();
        onClose();
      }}
    >
      <div className={styles.form}>
        <h2 id="edit-history-title" className={styles.title}>
          {RECORD_EDIT_COPY.historyTitle}
        </h2>
        <p className={styles.hint}>
          {line.date} · {line.summary}
        </p>
        {error && (
          <Notice
            tone="danger"
            actions={
              <Button type="button" variant="ghost" size="sm" onClick={() => setAttempt((n) => n + 1)}>
                다시 시도
              </Button>
            }
          >
            {error}
          </Notice>
        )}
        {items && items.length === 0 && <p className={styles.hint}>{RECORD_EDIT_COPY.historyEmpty}</p>}
        {items && items.length > 0 && (
          <ul className={styles.history}>
            {items.map((item, i) => (
              <li key={`${item.changedAt}-${i}`}>
                {historyChanges(item).map((text) => (
                  <span key={text} className={styles.change}>
                    {text}
                  </span>
                ))}
                <span className={styles.who}>
                  {item.staffName} · {changedAtText(item.changedAt)}
                </span>
              </li>
            ))}
          </ul>
        )}
        <div className={styles.actions}>
          {/* [?] 닫는 버튼 글자는 화면 설계에 없다. B-01 임시 비밀번호 창과 같이 [확인]으로 닫는다 */}
          <Button type="button" onClick={onClose}>
            확인
          </Button>
        </div>
      </div>
    </dialog>
  );
}
