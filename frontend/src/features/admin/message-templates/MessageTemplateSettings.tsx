"use client";

import { useEffect, useRef, useState, type FormEvent } from "react";
import { Badge } from "@/components/ui/Badge";
import { Button } from "@/components/ui/Button";
import { ErrorState } from "@/components/ui/ErrorState";
import fieldStyles from "@/components/ui/Field.module.css";
import { Notice } from "@/components/ui/Notice";
import { TextField } from "@/components/ui/TextField";
import { Toast } from "@/components/ui/Toast";
import {
  getHospital,
  getMessageTemplates,
  resetMessageTemplate,
  saveHospital,
  saveMessageTemplate,
  type HospitalInfo,
  type MessageTemplate,
  type MessageTemplateCode,
} from "@/lib/api/admin";
import { useLeaveConfirm } from "@/lib/hooks/useLeaveConfirm";
import { useQueryWithRetry } from "@/lib/hooks/useQueryWithRetry";
import { useSave } from "@/lib/hooks/useSave";
import { todayKst } from "@/lib/utils/date";
import {
  B04_COPY,
  BODY_MAX,
  HOSPITAL_VALUE_MAX,
  hospitalNameError,
  hospitalPhoneError,
  insertAt,
  placeholderError,
  PLACEHOLDERS,
  previewMessage,
  smsType,
  TEMPLATE_LABEL,
  toHospitalInput,
} from "./messageTemplateForm";
import adminStyles from "../rules/AdminForm.module.css";
import styles from "./MessageTemplateSettings.module.css";
import { HOSPITAL_PHONE_PLACEHOLDER } from "@/lib/utils/phone";

// B-04 문자 문구 · 병원 정보 (#180, FR-ADM-008, POL-CNT-005, 정책 4-3, 화면 설계 SCR-B04-01 ~ 07). 관리자만 (admin/layout.tsx, 서버도 막는다 NFR-SEC-002).
// 병원 이름 · 전화번호와 문구 2개를 고치고 [문구 저장]으로 바뀐 것만 저장한다. 예시 아이 '보리' 미리보기는 입력하는 대로 바뀐다.
// [기본 문구로 되돌리기]는 바로 서버에서 정책 4-3 문구로 되돌린다 (POST …/reset). 저장하면 B-06에 이력 (FR-ADM-006).
// 문구마다 '쓰는 곳'(SCR-B04-02)은 정책 4장에 문구가 없어 두지 않았다 [?].

type Bodies = Record<MessageTemplateCode, string>;

interface Loaded {
  hospital: HospitalInfo;
  templates: MessageTemplate[];
}

function loadB04(): Promise<Loaded> {
  return Promise.all([getHospital(), getMessageTemplates()]).then(([hospital, templates]) => ({ hospital, templates }));
}

function bodiesOf(templates: MessageTemplate[]): Bodies {
  return Object.fromEntries(templates.map((t) => [t.code, t.body])) as Bodies;
}

export function MessageTemplateSettings() {
  const today = todayKst();
  const { data, failure, loading, retry } = useQueryWithRetry(loadB04, []);
  // saved = 서버에 저장된 값. 되돌리기 · 일부 저장 뒤에는 그 부분만 바꾼다 (다른 칸의 입력은 그대로)
  const [saved, setSaved] = useState<{ hospital: HospitalInfo; bodies: Bodies } | null>(null);
  const [hospital, setHospital] = useState<HospitalInfo>({ name: "", phone: "" });
  const [bodies, setBodies] = useState<Bodies>({ VACCINE: "", GROOMING: "" });
  const [touched, setTouched] = useState(false);
  const [toast, setToast] = useState<string | null>(null);
  const textareas = useRef<Partial<Record<MessageTemplateCode, HTMLTextAreaElement | null>>>({});
  // 저장마다 키가 따로 (K15): 병원 정보 · 문구 2개 · 되돌리기
  const hospitalSave = useSave();
  const vaccineSave = useSave();
  const groomingSave = useSave();
  const resetSave = useSave();
  const templateSave: Record<MessageTemplateCode, ReturnType<typeof useSave>> = {
    VACCINE: vaccineSave,
    GROOMING: groomingSave,
  };

  useEffect(() => {
    if (!data) return;
    const b = bodiesOf(data.templates);
    setSaved({ hospital: data.hospital, bodies: b });
    setHospital(data.hospital);
    setBodies(b);
    setTouched(false);
  }, [data]);

  const hospitalDirty =
    saved !== null && JSON.stringify(toHospitalInput(hospital)) !== JSON.stringify(toHospitalInput(saved.hospital));
  const changedCodes = (data?.templates ?? []).map((t) => t.code).filter((c) => saved && bodies[c] !== saved.bodies[c]);
  const dirty = hospitalDirty || changedCodes.length > 0;
  const { leaveDialog } = useLeaveConfirm(dirty);
  const saving = hospitalSave.saving || vaccineSave.saving || groomingSave.saving || resetSave.saving;
  const busy = saving || loading;
  const saveFailure =
    hospitalSave.failure ?? vaccineSave.failure ?? groomingSave.failure ?? resetSave.failure ?? null;

  if (failure && !data) {
    return <ErrorState message={failure.message} onRetry={failure.retry ? retry : undefined} retrying={loading} />;
  }
  if (!data || !saved) return <div aria-busy="true" />;

  const nameMessage = touched ? hospitalNameError(hospital.name) : undefined;
  const phoneMessage = touched ? hospitalPhoneError(hospital.phone) : undefined;

  function clearFailures() {
    hospitalSave.clearFailure();
    vaccineSave.clearFailure();
    groomingSave.clearFailure();
    resetSave.clearFailure();
  }

  function updateHospital(patch: Partial<HospitalInfo>) {
    clearFailures();
    setHospital({ ...hospital, ...patch });
  }

  function updateBody(code: MessageTemplateCode, body: string) {
    clearFailures();
    setBodies((prev) => ({ ...prev, [code]: body }));
  }

  // 칸 넣기: 문구 칸에서 고른 자리(없으면 끝)에 넣고 커서를 칸 뒤로 둔다
  function insertPlaceholder(code: MessageTemplateCode, token: string) {
    const el = textareas.current[code];
    const body = bodies[code];
    const start = el?.selectionStart ?? body.length;
    const end = el?.selectionEnd ?? body.length;
    const next = insertAt(body, start, end, token);
    if (next.text.length > BODY_MAX) return;
    updateBody(code, next.text);
    requestAnimationFrame(() => {
      el?.focus();
      el?.setSelectionRange(next.caret, next.caret);
    });
  }

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (!saved) return;
    setTouched(true);
    if (
      hospitalNameError(hospital.name) ||
      hospitalPhoneError(hospital.phone) ||
      changedCodes.some((c) => placeholderError(bodies[c]))
    ) {
      return;
    }
    let next = saved;
    if (hospitalDirty) {
      const input = toHospitalInput(hospital);
      const result = await hospitalSave.save((key) => saveHospital(input, { idempotencyKey: key }), input);
      if (!result) return;
      next = { ...next, hospital: result };
      setSaved(next);
      setHospital(result);
    }
    for (const code of changedCodes) {
      const input = { code, body: bodies[code] };
      const result = await templateSave[code].save((key) => saveMessageTemplate(input, { idempotencyKey: key }), input);
      if (!result) return;
      next = { ...next, bodies: { ...next.bodies, [code]: result.body } };
      setSaved(next);
      setBodies((prev) => ({ ...prev, [code]: result.body }));
    }
    setTouched(false);
    setToast(B04_COPY.saved);
  }

  async function reset(code: MessageTemplateCode) {
    clearFailures();
    const result = await resetSave.save((key) => resetMessageTemplate(code, { idempotencyKey: key }), code);
    if (!result) return;
    // 되돌린 뒤 이전 문구를 다시 저장하면 같은 키로 옛 응답을 돌려받지 않게, 그 문구 저장 키를 새로 만든다 (PR #313 리뷰)
    templateSave[code].renewKey();
    setSaved((prev) => (prev ? { ...prev, bodies: { ...prev.bodies, [code]: result.body } } : prev));
    setBodies((prev) => ({ ...prev, [code]: result.body }));
    setToast(B04_COPY.saved);
  }

  return (
    <section className={adminStyles.page}>
      {leaveDialog}
      <h1 className={adminStyles.title}>문자 문구 · 병원 정보</h1>

      <form className={`${adminStyles.section} ${styles.stack}`} onSubmit={(e) => void submit(e)} noValidate>
        {saveFailure && <Notice tone="danger">{saveFailure.message}</Notice>}

        <div className={adminStyles.panel}>
          <h2 className={adminStyles.sectionTitle}>병원 정보</h2>
          <div className={`${adminStyles.card} ${adminStyles.fields} ${styles.hospital}`}>
            <TextField
              label="병원 이름"
              required
              value={hospital.name}
              onChange={(name) => updateHospital({ name })}
              maxLength={HOSPITAL_VALUE_MAX}
              disabled={busy}
              error={nameMessage}
            />
            <TextField
              label="병원 전화번호"
              type="tel"
              required
              value={hospital.phone}
              onChange={(phone) => updateHospital({ phone })}
              maxLength={HOSPITAL_VALUE_MAX}
              placeholder={HOSPITAL_PHONE_PLACEHOLDER}
              disabled={busy}
              error={phoneMessage}
            />
          </div>
        </div>

        {data.templates.map((t) => {
          const body = bodies[t.code];
          const missing = placeholderError(body);
          // 서버가 문구 칸으로 거절한 오류 (가장 긴 값으로 채우면 1000자를 넘음, #321). 정책 4-2 '입력 값 오류'를 칸에 붙인다
          const serverError = templateSave[t.code].failure?.fields.find((f) => f.field === "body")?.message;
          const bodyError = missing ?? serverError;
          const preview = previewMessage(body, hospital, today);
          return (
            <div key={t.code} className={`${adminStyles.section} ${adminStyles.panel}`}>
              <div className={styles.cardHead}>
                <h2 className={adminStyles.sectionTitle}>{TEMPLATE_LABEL[t.code]}</h2>
                <Button variant="secondary" size="sm" disabled={busy} onClick={() => void reset(t.code)}>
                  기본 문구로 되돌리기
                </Button>
              </div>
              <div className={`${adminStyles.card} ${styles.template}`}>
                <label className={`${fieldStyles.field} ${styles.bodyField}`}>
                  <span className={fieldStyles.label}>문구</span>
                  <textarea
                    ref={(el) => {
                      textareas.current[t.code] = el;
                    }}
                    className={`${fieldStyles.control} ${styles.body}`}
                    rows={4}
                    maxLength={BODY_MAX}
                    value={body}
                    onChange={(e) => updateBody(t.code, e.target.value)}
                    disabled={busy}
                    aria-invalid={bodyError ? true : undefined}
                  />
                  {bodyError && <span className={fieldStyles.error}>{bodyError}</span>}
                </label>
                <div className={styles.tokens}>
                  {PLACEHOLDERS.map((token) => (
                    <Button
                      key={token}
                      variant="secondary"
                      size="sm"
                      disabled={busy || body.length + token.length > BODY_MAX}
                      onClick={() => insertPlaceholder(t.code, token)}
                    >
                      {token}
                    </Button>
                  ))}
                </div>
                <div className={styles.preview} aria-label={`${TEMPLATE_LABEL[t.code]} 미리보기`}>
                  <p className={styles.previewHead}>
                    <span>미리보기</span>
                    <span>
                      {[...preview].length}자 <Badge tone="brand">{smsType(preview)}</Badge>
                    </span>
                  </p>
                  <p className={styles.previewBody}>{preview}</p>
                </div>
                <p className={`${adminStyles.guide} ${styles.note}`}>{B04_COPY.previewNote}</p>
              </div>
            </div>
          );
        })}

        <div className={adminStyles.footer}>
          <Button type="submit" loading={saving} disabled={!dirty || loading}>
            문구 저장
          </Button>
        </div>
      </form>
      {toast && <Toast message={toast} onClose={() => setToast(null)} />}
    </section>
  );
}
