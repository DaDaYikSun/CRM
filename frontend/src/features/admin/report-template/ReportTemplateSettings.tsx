"use client";

import { useEffect, useState, type FormEvent } from "react";
import { Button } from "@/components/ui/Button";
import { Checkbox } from "@/components/ui/Checkbox";
import { ErrorState } from "@/components/ui/ErrorState";
import fieldStyles from "@/components/ui/Field.module.css";
import { Notice } from "@/components/ui/Notice";
import { PageGuide } from "@/components/ui/PageGuide";
import { Select } from "@/components/ui/Select";
import { TextField } from "@/components/ui/TextField";
import { Toast } from "@/components/ui/Toast";
import { ReportSheet } from "@/features/report/ReportSheet";
import { getHospital, getReportTemplate, saveReportTemplate, type ReportTemplate } from "@/lib/api/admin";
import { useLeaveConfirm } from "@/lib/hooks/useLeaveConfirm";
import { useQueryWithRetry } from "@/lib/hooks/useQueryWithRetry";
import { useSave } from "@/lib/hooks/useSave";
import {
  CARE_MAX,
  CARE_NOTE_LABEL,
  FOOTER_MAX,
  PET_NAME_PLACEHOLDER,
  SECTION_LABELS,
  TEMPLATE_SAVED_TOAST,
  TITLE_MAX,
  periodMonths,
  PERIOD_OPTIONS,
  periodValue,
  previewReport,
  careNoteError,
  sectionError,
  titleError,
  toInput,
} from "./reportTemplateForm";
import adminStyles from "../rules/AdminForm.module.css";
import styles from "./ReportTemplateSettings.module.css";

// B-05 리포트 양식 (#181, FR-ADM-009, POL-RPT-001 · 002, 화면 설계 SCR-B05-01 ~ 07). 관리자만 (admin/layout.tsx, 서버도 막는다 NFR-SEC-002).
// 왼쪽에서 고르고, 오른쪽 A4 미리보기(S-10과 같은 종이)가 고르는 대로 바뀐다. 진료 내용은 꺼진 체크로만 보인다 (POL-RPT-002).
// 줄 수(지난 접종·미용 12 · 안내 5)는 고정값이라 칸이 없다 (POL-RPT-003, #277). 저장하면 B-06에 이력 (FR-ADM-006).
// 저장하면 정책 4-2 '리포트 양식 저장 (B-05)' 토스트 (#285).
export function ReportTemplateSettings() {
  const { data, failure, loading, retry } = useQueryWithRetry(getReportTemplate, []);
  // 미리보기의 병원 이름 · 전화번호는 B-04에서 정한 값 (POL-RPT-001, #180). 못 불러오면 예시 값
  const {
    data: hospital,
    failure: hospitalFailure,
    loading: hospitalLoading,
    retry: retryHospital,
  } = useQueryWithRetry(getHospital, []);
  const [form, setForm] = useState<ReportTemplate | null>(null);
  const [touched, setTouched] = useState(false);
  const { save, saving, failure: saveFailure, clearFailure } = useSave();
  const [toast, setToast] = useState<string | null>(null);

  useEffect(() => {
    if (!data) return;
    setForm(data);
    setTouched(false);
  }, [data]);

  const dirty = data !== null && form !== null && JSON.stringify(toInput(form)) !== JSON.stringify(toInput(data));
  const { leaveDialog } = useLeaveConfirm(dirty);
  // 저장 뒤 다시 불러오는 동안에도 입력을 막는다. 다시 불러온 값이 그 사이 입력을 덮어쓰지 않게 (PR #286 CodeRabbit)
  const busy = saving || loading;

  if (failure && !data) {
    return <ErrorState message={failure.message} onRetry={failure.retry ? retry : undefined} retrying={loading} />;
  }
  if (!form) return <div aria-busy="true" />;

  const titleMessage = touched ? titleError(form) : undefined;
  const sectionMessage = touched ? sectionError(form) : undefined;
  // 줄 수는 쓰는 동안 바로 알린다 (10줄, PR #420 리뷰)
  const careMessage = careNoteError(form);
  // 입력을 고치면 이전 저장 오류는 지운다 (PR #286 CodeRabbit)
  const update = (patch: Partial<ReportTemplate>) => {
    clearFailure();
    setForm({ ...form, ...patch });
  };

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (!form) return;
    setTouched(true);
    if (titleError(form) || sectionError(form) || careNoteError(form)) return;
    const input = toInput(form);
    const result = await save((key) => saveReportTemplate(input, { idempotencyKey: key }), input);
    if (result) {
      setToast(TEMPLATE_SAVED_TOAST);
      retry();
    }
  }

  return (
    <section className={adminStyles.page}>
      {leaveDialog}
      <div>
        <h1 className={adminStyles.title}>리포트 양식</h1>
        <PageGuide screen="B-05" />
      </div>

      <div className={styles.layout}>
        <form className={`${adminStyles.section} ${adminStyles.panel}`} onSubmit={(e) => void submit(e)} noValidate>
          {saveFailure && <Notice tone="danger">{saveFailure.message}</Notice>}
          <div className={`${adminStyles.card} ${adminStyles.fields}`}>
            <div className={styles.titleRow}>
              <TextField
                label="제목"
                required
                value={form.title}
                onChange={(title) => update({ title })}
                maxLength={TITLE_MAX}
                disabled={busy}
                error={titleMessage}
              />
              <Button
                variant="secondary"
                disabled={busy || form.title.length + PET_NAME_PLACEHOLDER.length > TITLE_MAX}
                onClick={() => update({ title: form.title + PET_NAME_PLACEHOLDER })}
              >
                {PET_NAME_PLACEHOLDER} 넣기
              </Button>
            </div>

            <fieldset className={styles.sections} aria-invalid={sectionMessage ? true : undefined}>
              <legend className={fieldStyles.label}>담을 항목</legend>
              {SECTION_LABELS.map(({ key, label }) => (
                <Checkbox
                  key={key}
                  label={label}
                  checked={form.sections[key]}
                  disabled={busy}
                  onChange={(checked) => update({ sections: { ...form.sections, [key]: checked } })}
                />
              ))}
              {sectionMessage && <p className={fieldStyles.error}>{sectionMessage}</p>}
            </fieldset>

            <Select
              label="지난 이력 기간"
              required
              options={PERIOD_OPTIONS}
              value={periodValue(form.historyMonths)}
              onChange={(value) => value !== "" && update({ historyMonths: periodMonths(value) })}
              disabled={busy}
            />

            <label className={fieldStyles.field}>
              <span className={fieldStyles.label}>아래 안내 문구</span>
              <textarea
                className={fieldStyles.control}
                rows={3}
                maxLength={FOOTER_MAX}
                value={form.footerNote ?? ""}
                onChange={(e) => update({ footerNote: e.target.value })}
                disabled={busy}
              />
            </label>

            {/* 병원 공통 안내 하나 (#413). 비우면 리포트에 이 칸이 없다 */}
            <label className={fieldStyles.field}>
              <span className={fieldStyles.label}>{CARE_NOTE_LABEL}</span>
              <textarea
                className={fieldStyles.control}
                rows={4}
                maxLength={CARE_MAX}
                value={form.careNote ?? ""}
                onChange={(e) => update({ careNote: e.target.value })}
                disabled={busy}
                aria-invalid={careMessage ? true : undefined}
              />
              {careMessage && <p className={fieldStyles.error}>{careMessage}</p>}
            </label>
          </div>
          <div className={adminStyles.footer}>
            <Button type="submit" loading={saving} disabled={!dirty}>
              양식 저장
            </Button>
          </div>
        </form>

        <div className={styles.preview} aria-label="A4 미리보기">
          {/* 병원 정보를 못 불러오면 알리고 다시 시도. 그동안 미리보기는 예시 병원 값 (PR #313 리뷰) */}
          {hospitalFailure && !hospital && (
            <ErrorState
              message={hospitalFailure.message}
              onRetry={hospitalFailure.retry ? retryHospital : undefined}
              retrying={hospitalLoading}
            />
          )}
          <ReportSheet data={previewReport(form, hospital ?? undefined)} preview />
        </div>
      </div>
      {toast && <Toast message={toast} onClose={() => setToast(null)} />}
    </section>
  );
}
