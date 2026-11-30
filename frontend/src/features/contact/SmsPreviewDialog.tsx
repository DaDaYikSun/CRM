"use client";

import { useEffect, useRef, useState } from "react";
import { Button } from "@/components/ui/Button";
import { Notice } from "@/components/ui/Notice";
import { ApiError, LOAD_FAILED_MESSAGE } from "@/lib/api/client";
import { previewSms, type SmsPreview } from "@/lib/api/contact";
import styles from "./contact.module.css";

// S-04 [문자 보내기] → (밤이면 경고 창) → 문구 미리보기 → [모의 발송으로 기록] (FR-CNT-007, 화면 설계 SCR-S04-02 · 07, #180).
// 문구는 서버가 기록할 문구와 같은 것을 받아 보여 준다 (POST /api/contacts/sms/preview). 문구 종류도 서버가 정한다 (T4).
// 문구 이름은 정책 4-3 표의 '접종 안내' · '미용 안내'.
const TEMPLATE_NAME: Record<SmsPreview["template"], string> = { VACCINE: "접종 안내", GROOMING: "미용 안내" };

export function SmsPreviewDialog({
  open,
  guardianId,
  scheduleIds,
  onCancel,
  onConfirm,
}: {
  open: boolean;
  guardianId: number;
  scheduleIds: number[];
  onCancel: () => void;
  /** [모의 발송으로 기록]. 기록은 부르는 쪽(ContactPanel)이 한다 */
  onConfirm: () => void;
}) {
  const dialog = useRef<HTMLDialogElement>(null);
  const [preview, setPreview] = useState<SmsPreview | null>(null);
  const [error, setError] = useState<string | null>(null);
  const ids = scheduleIds.join(",");

  useEffect(() => {
    if (!open) {
      dialog.current?.close();
      return;
    }
    if (!dialog.current?.open) dialog.current?.showModal();
    let stale = false;
    setPreview(null);
    setError(null);
    previewSms({ guardianId, items: ids.split(",").map((id) => ({ scheduleId: Number(id) })) })
      .then((p) => !stale && setPreview(p))
      .catch((e: unknown) => {
        if (stale) return;
        setError(e instanceof ApiError && e.status >= 400 && e.status < 500 ? e.message : LOAD_FAILED_MESSAGE);
      });
    return () => {
      stale = true;
    };
  }, [open, guardianId, ids]);

  return (
    <dialog ref={dialog} className={styles.dialog} aria-labelledby="sms-preview-title" onCancel={onCancel}>
      <p id="sms-preview-title" className={styles.hint}>
        {preview ? TEMPLATE_NAME[preview.template] : " "}
      </p>
      {preview && <p>{preview.body}</p>}
      {!preview && !error && <div aria-busy="true" />}
      {error && <Notice tone="danger">{error}</Notice>}
      <div className={styles.dialogActions}>
        <Button variant="secondary" onClick={onCancel}>
          취소
        </Button>
        <Button disabled={!preview} onClick={onConfirm}>
          모의 발송으로 기록
        </Button>
      </div>
    </dialog>
  );
}
