"use client";

import { useEffect, useMemo, useRef, useState, type KeyboardEvent } from "react";
import { Button } from "@/components/ui/Button";
import { Checkbox } from "@/components/ui/Checkbox";
import { ErrorState } from "@/components/ui/ErrorState";
import { Notice } from "@/components/ui/Notice";
import { Toast } from "@/components/ui/Toast";
import {
  getCoatIntervals,
  getVaccineRules,
  saveCoatIntervals,
  saveVaccineRules,
  type CoatInterval,
  type VaccineRuleGroup,
  type VaccineRuleRow,
} from "@/lib/api/admin";
import { useDialogFocus } from "@/lib/hooks/useDialogFocus";
import { useLeaveConfirm } from "@/lib/hooks/useLeaveConfirm";
import { useQueryWithRetry } from "@/lib/hooks/useQueryWithRetry";
import { useSave } from "@/lib/hooks/useSave";
import { isAgeRangeInvalid, isInvalid, RULE_COPY, toInt, toText } from "./ruleForm";
import styles from "./AdminForm.module.css";

// B-02 주기 규칙 (#175, FR-ADM-002 · 003). 관리자만 (admin/layout.tsx, 서버도 막는다 NFR-SEC-002).
// 접종 규칙 표와 미용 기본 간격을 따로 저장한다 (API가 다르다, API 설계 3-10). 저장하면 아직 오지 않은 예정일만 다시 계산 (POL-CYC-005).
// 입력 중 나가면 나가기 경고 (FR-COM-003, #184). 저장 전에 정책 4-2 확인 창을 띄운다 (#250 · #317).
// 두 부분을 [접종 규칙] [미용 기본 간격] 탭으로 나눈다 (#580, B-03 탭 #547과 같은 모양 · 동작).
// 안 고른 탭은 숨기기만 해서 입력이 남고, 나가기 확인 창은 지금처럼 하나다.

type Tab = "rules" | "coats";
const TABS: { value: Tab; label: string }[] = [
  { value: "rules", label: "접종 규칙" },
  { value: "coats", label: "미용 기본 간격" },
];
const KEY_STEP: Record<string, number | undefined> = { ArrowRight: 1, ArrowLeft: -1 };

type RuleField = "ageFromDays" | "ageToDays" | "intervalDays" | "doseCount";
type RuleDraft = Record<RuleField, string>;

const RULE_COLUMNS: { field: RuleField; label: string; optional: boolean }[] = [
  { field: "ageFromDays", label: "시작 나이(일)", optional: false },
  { field: "ageToDays", label: "끝 나이(일, 비우면 끝 없음)", optional: true },
  { field: "intervalDays", label: "간격(일)", optional: false },
  { field: "doseCount", label: "횟수(비우면 계속)", optional: true },
];

const RULE_ERROR_ID = "rule-settings-rule-error";
const COAT_ERROR_ID = "rule-settings-coat-error";

// DB 설계 4-7 vaccine_rule.phase
const PHASE_LABEL: Record<VaccineRuleRow["phase"], string> = {
  PRIMARY: "기초접종",
  BOOSTER: "추가접종",
  PREVENTIVE: "예방약",
};

function ruleDraft(rule: VaccineRuleRow): RuleDraft {
  return {
    ageFromDays: toText(rule.ageFromDays),
    ageToDays: toText(rule.ageToDays),
    intervalDays: toText(rule.intervalDays),
    doseCount: toText(rule.doseCount),
  };
}

export function RuleSettings() {
  // 두 영역을 따로 불러온다: 한쪽을 저장하고 다시 불러올 때 다른 쪽의 저장하지 않은 입력을 덮어쓰지 않게 (PR #246 리뷰)
  const ruleQuery = useQueryWithRetry(getVaccineRules, []);
  const coatQuery = useQueryWithRetry(getCoatIntervals, []);
  const groups = ruleQuery.data;
  const coats = coatQuery.data;

  const [rules, setRules] = useState<Record<number, RuleDraft>>({});
  const [majors, setMajors] = useState<Record<number, boolean>>({});
  const [weeks, setWeeks] = useState<Record<number, string>>({});
  const [rulesTouched, setRulesTouched] = useState(false);
  const [coatTouched, setCoatTouched] = useState(false);
  const [toast, setToast] = useState<string | null>(null);
  const [tab, setTab] = useState<Tab>("rules");
  const ruleSave = useSave();
  const coatSave = useSave();
  // 저장 전 확인 창 (정책 4-2 '주기 규칙 저장 확인 (B-02)'). 어느 저장을 기다리는지
  const [confirming, setConfirming] = useState<"rules" | "coats" | null>(null);
  const confirmDialog = useRef<HTMLDivElement>(null);
  useDialogFocus(confirmDialog, confirming !== null, () => setConfirming(null));

  // 불러온 값(저장 뒤 다시 불러온 값 포함)으로 그 영역의 입력 칸만 채운다
  useEffect(() => {
    if (!groups) return;
    setRules(Object.fromEntries(groups.flatMap((g) => g.rules.map((r) => [r.vaccineRuleId, ruleDraft(r)]))));
    setMajors(Object.fromEntries(groups.map((g) => [g.vaccineType.vaccineTypeId, g.vaccineType.isMajor])));
    setRulesTouched(false);
  }, [groups]);
  useEffect(() => {
    if (!coats) return;
    setWeeks(Object.fromEntries(coats.map((c) => [c.coatTypeId, toText(c.defaultGroomWeeks)])));
    setCoatTouched(false);
  }, [coats]);

  const changedGroups = useMemo<VaccineRuleGroup[]>(() => {
    if (!groups) return [];
    return groups.flatMap((g) => {
      const major = majors[g.vaccineType.vaccineTypeId] ?? g.vaccineType.isMajor;
      const changedRules = g.rules.filter((r) => {
        const d = rules[r.vaccineRuleId];
        return d && RULE_COLUMNS.some(({ field }) => d[field] !== toText(r[field]));
      });
      if (major === g.vaccineType.isMajor && changedRules.length === 0) return [];
      return [
        {
          vaccineType: { ...g.vaccineType, isMajor: major },
          rules: changedRules.map((r) => {
            const d = rules[r.vaccineRuleId];
            return {
              ...r,
              ageFromDays: toInt(d.ageFromDays) as number,
              ageToDays: toInt(d.ageToDays),
              intervalDays: toInt(d.intervalDays) as number,
              doseCount: toInt(d.doseCount),
            };
          }),
        },
      ];
    });
  }, [groups, rules, majors]);

  const changedCoats = useMemo<CoatInterval[]>(
    () =>
      (coats ?? [])
        .flatMap((c) => {
          const draft = weeks[c.coatTypeId];
          // 입력 칸을 채우기 전(첫 렌더)에는 바뀐 것으로 보지 않는다 (PR #246 리뷰)
          if (draft === undefined || draft === toText(c.defaultGroomWeeks)) return [];
          return [{ ...c, defaultGroomWeeks: toInt(draft) as number }];
        }),
    [coats, weeks],
  );

  const ruleErrors = Object.values(rules).some((d) => RULE_COLUMNS.some(({ field, optional }) => isInvalid(d[field], optional)));
  // 값 오류가 없을 때만 구간을 본다 (POL-ERR-006 순서)
  const rangeErrors = !ruleErrors && Object.values(rules).some((d) => isAgeRangeInvalid(d.ageFromDays, d.ageToDays));
  const coatErrors = Object.values(weeks).some((w) => isInvalid(w));
  const dirty = changedGroups.length > 0 || changedCoats.length > 0;
  const { leaveDialog } = useLeaveConfirm(dirty);

  function askRules() {
    setRulesTouched(true);
    if (ruleErrors || rangeErrors || changedGroups.length === 0) return;
    setConfirming("rules");
  }

  function askCoats() {
    setCoatTouched(true);
    if (coatErrors || changedCoats.length === 0) return;
    setConfirming("coats");
  }

  function confirmSave() {
    const which = confirming;
    setConfirming(null);
    if (which === "rules") void submitRules();
    if (which === "coats") void submitCoats();
  }

  async function submitRules() {
    const result = await ruleSave.save((key) => saveVaccineRules(changedGroups, { idempotencyKey: key }), changedGroups);
    if (result) {
      setToast(RULE_COPY.rulesSaved);
      ruleQuery.retry();
    }
  }

  async function submitCoats() {
    const result = await coatSave.save((key) => saveCoatIntervals(changedCoats, { idempotencyKey: key }), changedCoats);
    if (result) {
      setToast(RULE_COPY.rulesSaved);
      coatQuery.retry();
    }
  }

  // WAI-ARIA 탭: 좌우 방향키(순환) · Home · End로 옮기고 바로 고른다. 고른 탭만 Tab 키 순서에 둔다 (B-03과 같음)
  function move(event: KeyboardEvent<HTMLDivElement>) {
    const i = TABS.findIndex((t) => t.value === tab);
    const step = KEY_STEP[event.key];
    const next = step ? (i + step + TABS.length) % TABS.length : event.key === "Home" ? 0 : event.key === "End" ? TABS.length - 1 : -1;
    if (next < 0) return;
    event.preventDefault();
    setTab(TABS[next].value);
    event.currentTarget.querySelectorAll<HTMLButtonElement>("[role=tab]")[next]?.focus();
  }

  const loadFailure = (!groups && ruleQuery.failure) || (!coats && coatQuery.failure);
  if (loadFailure) {
    const retryBoth = () => {
      if (!groups) ruleQuery.retry();
      if (!coats) coatQuery.retry();
    };
    // 한쪽만 불러온 뒤 고친 입력이 있으면 링크를 막고 있으므로, 오류 화면에도 나가기 확인 창을 둔다 (PR #246 리뷰)
    return (
      <>
        {leaveDialog}
        <ErrorState
          message={loadFailure.message}
          onRetry={loadFailure.retry ? retryBoth : undefined}
          retrying={ruleQuery.loading || coatQuery.loading}
        />
      </>
    );
  }

  return (
    <section className={styles.page}>
      {leaveDialog}
      {toast && <Toast message={toast} onClose={() => setToast(null)} />}
      {confirming && (
        <div className={styles.backdrop}>
          <div
            ref={confirmDialog}
            className={styles.dialog}
            tabIndex={-1}
            role="alertdialog"
            aria-modal="true"
            aria-labelledby="rule-settings-confirm"
          >
            <p id="rule-settings-confirm" className={styles.dialogText}>
              {RULE_COPY.rulesConfirm}
            </p>
            <div className={styles.actions}>
              <Button variant="secondary" onClick={() => setConfirming(null)}>
                취소
              </Button>
              <Button onClick={confirmSave}>저장</Button>
            </div>
          </div>
        </div>
      )}
      <h1 className={styles.title}>주기 규칙</h1>
      <div role="tablist" aria-label="주기 규칙 탭" className={styles.tabs} onKeyDown={move}>
        {TABS.map((t) => (
          <button
            key={t.value}
            type="button"
            role="tab"
            id={`rule-tab-${t.value}`}
            aria-controls={`rule-panel-${t.value}`}
            aria-selected={t.value === tab}
            tabIndex={t.value === tab ? 0 : -1}
            className={styles.tab}
            onClick={() => setTab(t.value)}
          >
            {t.label}
          </button>
        ))}
      </div>

      {/* 탭 패널은 클래스 없는 div로 감싼다: .panel의 display: flex가 hidden을 덮지 않게 */}
      <div role="tabpanel" id="rule-panel-rules" aria-labelledby="rule-tab-rules" hidden={tab !== "rules"}>
        <div className={`${styles.section} ${styles.panel}`}>
          <h2 className={styles.sectionTitle}>접종 규칙</h2>
          <p className={styles.guide}>{RULE_COPY.majorGuide}</p>
          {rulesTouched && (ruleErrors || rangeErrors) && (
            <div id={RULE_ERROR_ID}>
              <Notice tone="danger">{ruleErrors ? RULE_COPY.invalid : RULE_COPY.ageRangeInvalid}</Notice>
            </div>
          )}
          {ruleSave.failure && <Notice tone="danger">{ruleSave.failure.message}</Notice>}
          <div className={styles.card} aria-busy={!groups}>
            <table className={styles.table}>
              <thead>
                <tr>
                  <th scope="col">구분</th>
                  {RULE_COLUMNS.map((c) => (
                    <th key={c.field} scope="col">
                      {c.label}
                    </th>
                  ))}
                </tr>
              </thead>
              <tbody>
                {(groups ?? []).map((g) => (
                  <RuleGroupRows
                    key={g.vaccineType.vaccineTypeId}
                    group={g}
                    major={majors[g.vaccineType.vaccineTypeId] ?? g.vaccineType.isMajor}
                    onMajor={(value) => setMajors((m) => ({ ...m, [g.vaccineType.vaccineTypeId]: value }))}
                    drafts={rules}
                    showErrors={rulesTouched}
                    showRangeErrors={rulesTouched && !ruleErrors}
                    disabled={ruleSave.saving}
                    onChange={(ruleId, field, value) =>
                      setRules((all) => ({ ...all, [ruleId]: { ...all[ruleId], [field]: value } }))
                    }
                  />
                ))}
              </tbody>
            </table>
          </div>
          <p className={styles.guide}>{RULE_COPY.rulesGuide}</p>
          <div className={styles.footer}>
            <Button onClick={askRules} loading={ruleSave.saving} disabled={changedGroups.length === 0}>
              접종 규칙 저장
            </Button>
          </div>
        </div>
      </div>

      <div role="tabpanel" id="rule-panel-coats" aria-labelledby="rule-tab-coats" hidden={tab !== "coats"}>
        <div className={`${styles.section} ${styles.panel}`}>
          <h2 className={styles.sectionTitle}>미용 기본 간격</h2>
          {coatTouched && coatErrors && (
            <div id={COAT_ERROR_ID}>
              <Notice tone="danger">{RULE_COPY.invalid}</Notice>
            </div>
          )}
          {coatSave.failure && <Notice tone="danger">{coatSave.failure.message}</Notice>}
          <div className={styles.card} aria-busy={!coats}>
            <table className={styles.table}>
              <thead>
                <tr>
                  <th scope="col">털 유형</th>
                  <th scope="col">기본 간격(주)</th>
                </tr>
              </thead>
              <tbody>
                {(coats ?? []).map((c) => {
                  const value = weeks[c.coatTypeId] ?? "";
                  const invalid = coatTouched && isInvalid(value);
                  return (
                    <tr key={c.coatTypeId}>
                      <td>{c.name}</td>
                      <td>
                        <input
                          className={styles.number}
                          type="number"
                          min={1}
                          inputMode="numeric"
                          aria-label={`${c.name} 기본 간격(주)`}
                          aria-invalid={invalid}
                          aria-describedby={invalid ? COAT_ERROR_ID : undefined}
                          disabled={coatSave.saving}
                          value={value}
                          onChange={(e) => setWeeks((w) => ({ ...w, [c.coatTypeId]: e.target.value }))}
                        />
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
          <p className={styles.guide}>{RULE_COPY.rulesGuide}</p>
          <div className={styles.footer}>
            <Button onClick={askCoats} loading={coatSave.saving} disabled={changedCoats.length === 0}>
              미용 간격 저장
            </Button>
          </div>
        </div>
      </div>
    </section>
  );
}

function RuleGroupRows({
  group,
  major,
  onMajor,
  drafts,
  showErrors,
  showRangeErrors,
  disabled,
  onChange,
}: {
  group: VaccineRuleGroup;
  major: boolean;
  onMajor: (value: boolean) => void;
  drafts: Record<number, RuleDraft>;
  showErrors: boolean;
  showRangeErrors: boolean;
  disabled: boolean;
  onChange: (ruleId: number, field: RuleField, value: string) => void;
}) {
  const { vaccineType } = group;
  return (
    <>
      <tr className={styles.typeRow}>
        <td colSpan={RULE_COLUMNS.length + 1}>
          <Checkbox label={`${vaccineType.name} · 주요 접종`} checked={major} onChange={onMajor} />
        </td>
      </tr>
      {group.rules.map((rule) => {
        const draft = drafts[rule.vaccineRuleId];
        if (!draft) return null;
        return (
          <tr key={rule.vaccineRuleId}>
            <td>
              {PHASE_LABEL[rule.phase]}
              {/* 규칙 근거 메모: 값끼리 엮여 있어 근거를 보고 고치게 (PR #246 리뷰). 터치 화면에서도 보이게 title이 아니라 글자로 */}
              {rule.note && <span className={styles.note}>{rule.note}</span>}
            </td>
            {RULE_COLUMNS.map(({ field, label, optional }) => {
              // 끝 나이 ≤ 시작 나이는 끝 나이 칸에 표시한다 (정책 4-2 '끝 나이를 다시 입력해 주세요')
              const invalid =
                (showErrors && isInvalid(draft[field], optional)) ||
                (field === "ageToDays" && showRangeErrors && isAgeRangeInvalid(draft.ageFromDays, draft.ageToDays));
              return (
              <td key={field}>
                <input
                  className={styles.number}
                  type="number"
                  min={1}
                  inputMode="numeric"
                  aria-label={`${vaccineType.name} ${PHASE_LABEL[rule.phase]} ${label}`}
                  aria-invalid={invalid}
                  aria-describedby={invalid ? RULE_ERROR_ID : undefined}
                  disabled={disabled}
                  value={draft[field]}
                  onChange={(e) => onChange(rule.vaccineRuleId, field, e.target.value)}
                />
              </td>
              );
            })}
          </tr>
        );
      })}
    </>
  );
}
