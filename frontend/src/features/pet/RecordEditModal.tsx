"use client";

import { useEffect, useRef, useState } from "react";
import { Button } from "@/components/ui/Button";
import { Notice } from "@/components/ui/Notice";
import { SegmentedControl } from "@/components/ui/SegmentedControl";
import { TextField } from "@/components/ui/TextField";
import { ApiError, newIdempotencyKey, SAVE_FAILED_MESSAGE } from "@/lib/api/client";
import type { TalkedWith } from "@/lib/api/contact";
import type { TimelineLine } from "@/lib/api/pet";
import { editContact, editVisit } from "@/lib/api/recordEdit";
import { useLeaveConfirm } from "@/lib/hooks/useLeaveConfirm";
import { todayKst } from "@/lib/utils/date";
import { MEMO_MAX, VISIT_COPY, isBroughtByValid } from "@/features/visit/visitRules";
import {
  buildEditInput,
  canSaveEdit,
  contactFields,
  FIELD_LABEL,
  initialForm,
  isEditDirty,
  RECORD_EDIT_COPY,
  type EditForm,
} from "./recordEditRules";
import styles from "./recordEdit.module.css";
import { PHONE_PLACEHOLDER } from "@/lib/utils/phone";
import { clipChars } from "@/lib/utils/text";

// S-07 기록 수정 창 (FR-COM-004, POL-DATA-006, 화면 설계 SCR-COM-15 · SCR-S07-02 · 04, #178).
// [수정]은 서버 editable이 true인 줄에만 보인다. 서버도 같은 조건으로 막는다 (403 EDIT_NOT_ALLOWED, NFR-SEC-002).
// 날짜 · 종류 · 결과 · 방법은 고치지 않는다 (API 설계 3-5 · 3-6). 저장 키 (K15): 같은 내용으로 다시 보낼 때만 같은 키.
export function RecordEditModal({
  line,
  groomer,
  onSaved,
  onClose,
}: {
  line: TimelineLine;
  groomer: boolean;
  onSaved: (message: string) => void;
  onClose: () => void;
}) {
  const today = todayKst();
  const dialog = useRef<HTMLDialogElement>(null);
  const [form, setForm] = useState<EditForm>(() => initialForm(line, groomer));
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const lastSent = useRef<{ body: string; key: string } | null>(null);
  const dirty = isEditDirty(line, form, groomer);
  const { leaveDialog, confirmLeave } = useLeaveConfirm(dirty);
  const fields = contactFields(line);
  const set = (patch: Partial<EditForm>) => setForm((f) => ({ ...f, ...patch }));

  useEffect(() => {
    dialog.current?.showModal();
  }, []);

  async function save() {
    const input = buildEditInput(line, form, groomer);
    const body = JSON.stringify(input);
    const key = lastSent.current?.body === body ? lastSent.current.key : newIdempotencyKey();
    lastSent.current = { body, key };
    setSaving(true);
    setError(null);
    try {
      if (line.kind === "CONTACT") await editContact(line.id, input, key);
      else await editVisit(line.id, input, key);
      onSaved(RECORD_EDIT_COPY.saved);
    } catch (e) {
      // 4xx는 서버 문구 (고칠 수 없는 기록 · 권한 · 입력 확인). 입력은 그대로 둔다 (POL-ERR-002)
      setError(e instanceof ApiError && e.status >= 400 && e.status < 500 ? e.message : SAVE_FAILED_MESSAGE);
    } finally {
      setSaving(false);
    }
  }

  return (
    <dialog
      ref={dialog}
      className={styles.dialog}
      aria-labelledby="record-edit-title"
      onCancel={(e) => {
        e.preventDefault();
        if (!saving) confirmLeave(onClose);
      }}
    >
      <form
        className={styles.form}
        onSubmit={(e) => {
          e.preventDefault();
          void save();
        }}
      >
        <h2 id="record-edit-title" className={styles.title}>
          {RECORD_EDIT_COPY.editTitle}
        </h2>
        <p className={styles.hint}>
          {line.date} · {line.summary}
        </p>
        {line.kind !== "CONTACT" && (
          <TextField
            label={VISIT_COPY.broughtByLabel}
            type="tel"
            value={form.broughtBy}
            maxLength={13}
            placeholder={PHONE_PLACEHOLDER}
            autoComplete="off"
            error={isBroughtByValid(form.broughtBy) ? undefined : RECORD_EDIT_COPY.valueCheck}
            onChange={(v) => set({ broughtBy: v })}
          />
        )}
        {line.kind === "CONTACT" && fields.talkedWith && (
          <SegmentedControl<TalkedWith>
            label={FIELD_LABEL.talkedWith}
            options={[
              { value: "SELF", label: "본인" },
              { value: "FAMILY", label: "가족" },
            ]}
            value={form.talkedWith as TalkedWith}
            onChange={(v) => set({ talkedWith: v })}
          />
        )}
        {line.kind === "CONTACT" && fields.nextContactDate && (
          <TextField
            label={FIELD_LABEL.nextContactDate}
            required
            type="date"
            value={form.nextContactDate}
            min={today}
            onChange={(v) => set({ nextContactDate: v })}
          />
        )}
        <label className={styles.memo}>
          <span>{FIELD_LABEL.memo}</span>
          <textarea
            value={form.memo}
            rows={3}
            onChange={(e) => set({ memo: clipChars(form.memo, e.target.value, MEMO_MAX) })}
          />
          <span className={styles.hint}>{VISIT_COPY.memoGuide}</span>
        </label>
        <p className={styles.hint}>{RECORD_EDIT_COPY.guide}</p>
        {error && <Notice tone="danger">{error}</Notice>}
        <div className={styles.actions}>
          <Button type="button" variant="secondary" disabled={saving} onClick={() => confirmLeave(onClose)}>
            취소
          </Button>
          <Button type="submit" loading={saving} disabled={!dirty || !canSaveEdit(line, form, today)}>
            저장
          </Button>
        </div>
      </form>
      {leaveDialog}
    </dialog>
  );
}
