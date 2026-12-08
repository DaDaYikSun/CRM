"use client";

import { useEffect, useRef, useState } from "react";
import { Button } from "@/components/ui/Button";
import { Notice } from "@/components/ui/Notice";
import { SegmentedControl } from "@/components/ui/SegmentedControl";
import { Select } from "@/components/ui/Select";
import { TextField } from "@/components/ui/TextField";
import { ApiError, LOAD_FAILED_MESSAGE, newIdempotencyKey, SAVE_FAILED_MESSAGE } from "@/lib/api/client";
import { fetchGuardianDetail, fetchVaccineTypes, type VaccineTypeOption } from "@/lib/api/customer";
import { fetchPetTimeline } from "@/lib/api/pet";
import { recordVisit, type VisitServiceType } from "@/lib/api/visit";
import { useLeaveConfirm } from "@/lib/hooks/useLeaveConfirm";
import { todayKst } from "@/lib/utils/date";
import { formatHospitalPhone, phoneLast4 } from "@/lib/utils/phone";
import {
  broughtByValue,
  canSave,
  isBroughtByValid,
  isVisitDirty,
  MEMO_MAX,
  savedMessage,
  VISIT_COPY,
} from "./visitRules";
import styles from "./visit.module.css";
import { PHONE_PLACEHOLDER } from "@/lib/utils/phone";
import { clipChars } from "@/lib/utils/text";

/** 데려온 번호를 찾으려고 지난 기록을 넘기는 최대 쪽 수 (#444) */
const LAST_BROUGHT_BY_MAX_PAGES = 5;

// CMP VisitRecordModal (S-09, FR-VIS-001 · 002, 화면 설계 SCR-S09). S-07 · S-11 위에 연다.
// 미용사는 접종 구분이 꺼진다 (서버도 403, T3). 데려온 사람 번호(FR-VIS-004)는 #178: 보호자 정보는 바꾸지 않는다.
// 나가기 경고 (#184 훅, #243): 입력이 있으면 [취소] · Esc에 확인 창. 이 모달은 showModal()로 최상단 층에 뜨므로
// 확인 창을 모달 <dialog> 안에 그린다 (밖에 그리면 모달 뒤에 가려져 보이지도 눌리지도 않는다).
// 저장 키 (K15): 같은 내용으로 다시 보내면 같은 키라 두 번 저장되지 않고, 내용을 고치면 새 키로 보낸다.
export function VisitRecordModal({
  petId,
  petName,
  guardianId,
  initialService,
  groomer,
  initialVaccineTypeId,
  initialVisitDate,
  onSaved,
  onClose,
}: {
  petId: number;
  petName: string;
  /** 보조 연락처로 채우기에 쓴다 (#444). 미용사는 전체 번호를 못 보므로 버튼이 없다 (POL-ACC-011) */
  guardianId?: number;
  initialService: VisitServiceType;
  groomer: boolean;
  /** 예약 모달(S-13)에서 열 때 예약한 접종 종류 · 예약 날짜로 채운다 (#689) */
  initialVaccineTypeId?: number;
  initialVisitDate?: string;
  onSaved: (message: string) => void;
  onClose: () => void;
}) {
  const today = todayKst();
  const dialog = useRef<HTMLDialogElement>(null);
  const openedService: VisitServiceType = groomer ? "GROOMING" : initialService;
  const [service, setService] = useState<VisitServiceType>(openedService);
  const [types, setTypes] = useState<VaccineTypeOption[]>([]);
  const [openedVaccineTypeId] = useState(initialVaccineTypeId === undefined ? "" : String(initialVaccineTypeId));
  const [vaccineTypeId, setVaccineTypeId] = useState(openedVaccineTypeId);
  // 모달을 연 날짜. '입력 있음' 비교에만 쓴다: 연 채로 자정을 넘겨도 손대지 않은 날짜를 입력으로 보지 않게 (PR #254 리뷰)
  const [openedDate] = useState(initialVisitDate ?? today);
  const [visitDate, setVisitDate] = useState(openedDate);
  const [memo, setMemo] = useState("");
  // 데려온 사람 번호 (FR-VIS-004, POL-REG-006): 주 보호자와 다른 가족이 데려왔을 때만 적는다. 그날 방문 기록에만 남는다
  const [broughtBy, setBroughtBy] = useState("");
  // 빠른 입력 버튼에 쓸 번호 (#444). 못 불러오면 버튼만 없다 (편의 기능이라 오류를 띄우지 않는다)
  const [subPhone, setSubPhone] = useState<string | null>(null);
  const [lastBroughtBy, setLastBroughtBy] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [typesFailed, setTypesFailed] = useState(false);
  const [typesAttempt, setTypesAttempt] = useState(0);
  // 저장 키는 저장이 성공할 때까지 그대로 쓴다 (K15). 응답을 못 받은 뒤 내용을 고쳐 보내면 서버가 409 IDEMPOTENCY_BODY_CHANGED를
  // 준다: 처음 방문이 이미 저장됐으니 저장된 것으로 닫는다. 내용마다 새 키를 쓰면 같은 방문이 두 번 저장됐다 (#475)
  const saveKey = useRef<string | null>(null);
  const { leaveDialog, confirmLeave } = useLeaveConfirm(
    isVisitDirty({ service, vaccineTypeId, visitDate, memo, broughtBy }, openedService, openedDate, openedVaccineTypeId),
  );

  useEffect(() => {
    dialog.current?.showModal();
  }, []);

  useEffect(() => {
    if (groomer) return;
    setTypesFailed(false);
    fetchVaccineTypes()
      .then(setTypes)
      .catch(() => setTypesFailed(true));
  }, [groomer, typesAttempt]);

  // 미용사에게는 전체 번호를 주지 않는다 (POL-ACC-011): 데스크 · 관리자만 부른다
  useEffect(() => {
    if (groomer) return;
    // 아이 · 보호자가 바뀌면 옛 응답과 옛 번호를 버린다 (PR #521 CodeRabbit 리뷰)
    let stale = false;
    setSubPhone(null);
    setLastBroughtBy(null);
    if (guardianId !== undefined) {
      fetchGuardianDetail(guardianId)
        .then((d) => !stale && setSubPhone(d.guardian.subPhone))
        .catch(() => !stale && setSubPhone(null));
    }
    // 연락 기록이 쪽을 채워도 지난 방문의 번호를 찾도록 최근 순으로 쪽을 넘긴다.
    // shortcut: 5쪽(100줄)까지만 본다. 그 밖이면 버튼이 없다, 자주 놓치면 서버에 '최근 데려온 번호'를 더한다
    (async () => {
      for (let page = 1; page <= LAST_BROUGHT_BY_MAX_PAGES; page++) {
        const t = await fetchPetTimeline(petId, page);
        const found = t.items.find((l) => l.kind !== "CONTACT" && l.broughtByPhone)?.broughtByPhone;
        if (stale) return;
        if (found) return setLastBroughtBy(found);
        if (page * t.size >= t.total) return;
      }
    })().catch(() => !stale && setLastBroughtBy(null));
    return () => {
      stale = true;
    };
  }, [groomer, guardianId, petId]);

  async function save() {
    const input = {
      serviceType: service,
      vaccineTypeId: service === "VACCINE" ? Number(vaccineTypeId) : null,
      visitDate,
      memo: memo.trim() || null,
      broughtByPhone: broughtByValue(broughtBy),
    };
    if (saveKey.current === null) saveKey.current = newIdempotencyKey();
    const key = saveKey.current;
    setSaving(true);
    setError(null);
    try {
      await recordVisit(petId, input, key);
      onSaved(savedMessage(service));
    } catch (e) {
      if (e instanceof ApiError && e.code === "IDEMPOTENCY_BODY_CHANGED") {
        // 처음 저장이 끝났다. 화면이 새로 불러와 저장된 방문을 보인다. 재시도에서 구분을 바꿨을 수 있어 구분별 저장 문구 대신
        // 정책 4-2 '같은 저장을 고쳐 다시 보냄'을 알린다 (PR #476 CodeRabbit 리뷰, #507)
        onSaved(e.message);
        return;
      }
      // 자동으로 다시 보내지 않고 입력을 둔다 (POL-ERR-002). 4xx는 서버 문구(무지개다리 · 권한 · 입력 확인)
      // 서버가 답한 입력 거절(4xx)은 서버도 그 키를 기억하지 않는다: 다음 저장은 새 키로 시작한다.
      // 5xx는 첫 저장이 아직 처리 중일 수 있어 같은 키를 유지한다 (새 키로 보내면 같은 방문이 두 번 저장된다)
      if (e instanceof ApiError && e.status >= 400 && e.status < 500) saveKey.current = null;
      setError(e instanceof ApiError && e.status >= 400 && e.status < 500 ? e.message : SAVE_FAILED_MESSAGE);
    } finally {
      setSaving(false);
    }
  }

  return (
    <dialog
      ref={dialog}
      className={styles.dialog}
      aria-labelledby="visit-title"
      onCancel={(e) => {
        e.preventDefault(); // Esc: 저장 중에는 닫지 않는다 (늦게 끝난 저장이 다음 모달을 닫지 않게)
        // 확인 창이 떠 있을 때의 Esc는 확인 창이 먼저 받아 막으므로(useDialogFocus) 여기까지 오지 않는다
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
        <h2 id="visit-title" className={styles.title}>
          {petName} 방문 기록
        </h2>
        <SegmentedControl<VisitServiceType>
          label="구분"
          options={[
            { value: "VACCINE", label: "접종", disabled: groomer },
            { value: "GROOMING", label: "미용" },
          ]}
          value={service}
          onChange={setService}
        />
        {service === "VACCINE" && (
          <Select
            label="접종 종류"
            required
            placeholder="선택"
            options={types.map((t) => ({ value: String(t.vaccineTypeId), label: t.name }))}
            value={vaccineTypeId}
            onChange={setVaccineTypeId}
          />
        )}
        {service === "VACCINE" && typesFailed && (
          <Notice
            tone="danger"
            actions={
              <Button type="button" variant="ghost" size="sm" onClick={() => setTypesAttempt((n) => n + 1)}>
                다시 시도
              </Button>
            }
          >
            {LOAD_FAILED_MESSAGE}
          </Notice>
        )}
        <TextField
          label={service === "VACCINE" ? "방문 날짜" : "미용 날짜"}
          required
          type="date"
          value={visitDate}
          max={today}
          onChange={setVisitDate}
        />
        <TextField
          label={VISIT_COPY.broughtByLabel}
          type="tel"
          value={broughtBy}
          maxLength={13}
          placeholder={PHONE_PLACEHOLDER}
          autoComplete="off"
          error={isBroughtByValid(broughtBy) ? undefined : VISIT_COPY.valueCheck}
          hint={VISIT_COPY.broughtByHint}
          onChange={setBroughtBy}
        />
        {(subPhone || lastBroughtBy) && (
          <div className={styles.quickFill}>
            {subPhone && (
              <Button size="sm" variant="secondary" onClick={() => setBroughtBy(formatHospitalPhone(subPhone))}>
                {VISIT_COPY.fillSubPhone}
              </Button>
            )}
            {lastBroughtBy && (
              <Button size="sm" variant="secondary" onClick={() => setBroughtBy(formatHospitalPhone(lastBroughtBy))}>
                {VISIT_COPY.fillLastBroughtBy} (뒤 {phoneLast4(lastBroughtBy)})
              </Button>
            )}
          </div>
        )}
        <label className={styles.memo}>
          <span>메모</span>
          <textarea value={memo} rows={3} onChange={(e) => setMemo(clipChars(memo, e.target.value, MEMO_MAX))} />
          <span className={styles.hint}>{VISIT_COPY.memoGuide}</span>
        </label>
        <p className={styles.hint}>{VISIT_COPY.guide[service]}</p>
        {error && <Notice tone="danger">{error}</Notice>}
        <div className={styles.actions}>
          <Button type="button" variant="secondary" disabled={saving} onClick={() => confirmLeave(onClose)}>
            취소
          </Button>
          <Button type="submit" loading={saving} disabled={!canSave(service, vaccineTypeId, visitDate, memo, today, broughtBy)}>
            저장
          </Button>
        </div>
      </form>
      {leaveDialog}
    </dialog>
  );
}
