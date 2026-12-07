"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import Link from "next/link";
import { Badge } from "@/components/ui/Badge";
import { Button } from "@/components/ui/Button";
import { Checkbox } from "@/components/ui/Checkbox";
import { ErrorState } from "@/components/ui/ErrorState";
import { Notice } from "@/components/ui/Notice";
import { SegmentedControl } from "@/components/ui/SegmentedControl";
import { TextField } from "@/components/ui/TextField";
import { Toast } from "@/components/ui/Toast";
import { LOAD_FAILED_MESSAGE, newIdempotencyKey } from "@/lib/api/client";
import { loadFailure, saveFailure, type Failure } from "@/lib/api/failure";
import { useLeaveConfirm } from "@/lib/hooks/useLeaveConfirm";
import {
  fetchCurrentRole,
  fetchGuardianDetail,
  revertRainbow,
  updateGuardian,
  type GuardianDetail as Detail,
  type GuardianDetailPet,
} from "@/lib/api/customer";
import { formatPhone, normalizePhone, PHONE_PLACEHOLDER } from "@/lib/utils/phone";
import {
  CONTACT_TIME_NOTE_MAX,
  GUARDIAN_COPY,
  RESPONSE_PATTERN_NOTE,
  householdNextLine,
  responsePatternText,
  GUARDIAN_SAVED_TOAST,
  REVERTED_TOAST,
  TAG_LABELS,
  TAG_ORDER,
  applyEdits,
  buildGuardianPatch,
  guardianFormErrors,
  holdLabel,
  revertConfirmMessage,
  toggleTag,
  type GuardianFormState,
} from "./guardianRules";
import { ContactHistoryTable } from "./ContactHistoryTable";
import { isHeld } from "@/features/customer/rainbow/rainbowRules";
import { todayKst } from "@/lib/utils/date";
import styles from "./GuardianDetail.module.css";

function toForm(d: Detail): GuardianFormState {
  const g = d.guardian;
  return {
    name: g.name,
    phone: g.phone,
    subPhone: g.subPhone ?? "",
    preferredContact: g.preferredContact ?? "",
    tags: g.tags,
    contactTimeNote: g.contactTimeNote ?? "",
  };
}

const PREFERRED_LABEL = { PHONE: "전화", SMS: "문자" } as const;

// S-06 보호자 상세 · 수정 · 무지개다리 되돌리기 (#151, FR-CUS-008). 관리자 · 데스크만 (POL-ACC-011, 서버도 막는다).
// 연락 기록 표는 #158이 이 페이지에 추가한다.
export function GuardianDetail({ guardianId }: { guardianId: number }) {
  const [detail, setDetail] = useState<Detail | null>(null);
  const [loadError, setLoadError] = useState<Failure | null>(null);
  const [isAdmin, setIsAdmin] = useState(false);
  const [editing, setEditing] = useState(false);
  const [form, setForm] = useState<GuardianFormState | null>(null);
  // 수정을 열 때의 서버 값: 그 뒤 조회로 상세가 바뀌어도 사용자가 고친 칸만 구분한다
  const [editBase, setEditBase] = useState<GuardianFormState | null>(null);
  const [showErrors, setShowErrors] = useState(false);
  const [saving, setSaving] = useState(false);
  const [reverting, setReverting] = useState(false);
  const [saveError, setSaveError] = useState<string | null>(null);
  const [toast, setToast] = useState<string | null>(null);
  const [revertTarget, setRevertTarget] = useState<GuardianDetailPet | null>(null);
  const [revertError, setRevertError] = useState<string | null>(null);
  // 폼 하나에 저장 키 하나 (K15). 성공하면 지운다
  const saveKey = useRef<string | null>(null);
  const saveBody = useRef<string | null>(null);
  const sentFields = useRef<(keyof GuardianFormState)[]>([]); // 앞선 저장 요청에 담은 칸 (응답을 잃은 뒤 재시도 병합용)
  const revertKey = useRef<string | null>(null);

  // 저장 · 되돌리기 뒤에도 부른다. 시작할 때 이전 오류를 비워 [다시 시도]로 돌아올 수 있게 한다 (#636)
  // 응답 순서 확인: 저장 · 다른 조회가 더 나중에 시작됐으면 이 조회의 응답은 버린다 (옛 값이 저장 결과를 덮지 않게)
  const loadSeq = useRef(0);
  const load = useCallback(() => {
    const seq = ++loadSeq.current;
    setLoadError(null);
    return fetchGuardianDetail(guardianId)
      .then((d) => seq === loadSeq.current && setDetail(d))
      .catch((e: unknown) => seq === loadSeq.current && setLoadError(loadFailure(e)));
  }, [guardianId]);

  useEffect(() => {
    void load();
  }, [load]);

  // 버튼 숨김은 편의일 뿐이고 서버가 관리자만 허용한다. 역할을 못 받으면 버튼을 보이지 않는다
  useEffect(() => {
    fetchCurrentRole()
      .then((me) => setIsAdmin(me.role === "ADMIN"))
      .catch(() => setIsAdmin(false));
  }, []);

  const closeToast = useCallback(() => setToast(null), []);
  // 연락처 수정 중 바꾼 칸이 있으면 나가기 경고 (FR-COM-003, #184)
  const dirty = editing && form !== null && editBase !== null && JSON.stringify(form) !== JSON.stringify(editBase);
  const { leaveDialog, confirmLeave } = useLeaveConfirm(dirty);

  // 다시 읽기만 실패하면 보던 상세는 두고 위에 오류와 [다시 시도]를 띄운다 (POL-ERR-001, #636)
  const loadNotice = loadError && <ErrorState message={loadError.message} onRetry={loadError.retry ? load : undefined} />;
  if (!detail) return loadNotice || null;
  const g = detail.guardian;

  function startEdit() {
    sentFields.current = [];
    setEditBase(toForm(detail!));
    setForm(toForm(detail!));
    setShowErrors(false);
    setSaveError(null);
    setEditing(true);
  }

  async function save() {
    // 되돌리기 중에는 저장하지 않는다 (서로 막아, 저장 응답이 되돌리기 뒤 조회를 버리지 않게)
    if (!form || !detail || !editBase || reverting) return;
    setShowErrors(true);
    if (Object.keys(guardianFormErrors(form)).length > 0) return;
    setSaving(true);
    setSaveError(null);
    let base = detail;
    if (saveKey.current !== null) {
      // 앞선 저장의 결과를 모른다(응답 유실): 서버가 이미 저장했을 수 있으니 서버 상태를 기준으로 바뀐 칸을 다시 가린다
      try {
        base = await fetchGuardianDetail(guardianId);
        loadSeq.current++;
        setDetail(base);
      } catch {
        setSaveError(LOAD_FAILED_MESSAGE);
        setSaving(false);
        return;
      }
    }
    const patch = buildGuardianPatch(toForm(base), applyEdits(toForm(base), editBase ?? toForm(base), form, sentFields.current));
    if (!patch) {
      saveKey.current = null;
      sentFields.current = [];
      setSaving(false);
      setEditing(false);
      return;
    }
    // 응답을 잃은 뒤 내용을 고쳐 다시 보내면 옛 응답이 돌아오지 않게, 본문이 바뀌면 키를 새로 만든다
    const body = JSON.stringify(patch);
    if (saveKey.current === null || saveBody.current !== body) {
      saveKey.current = newIdempotencyKey();
      saveBody.current = body;
    }
    sentFields.current = Object.keys(patch) as (keyof GuardianFormState)[];
    try {
      const updated = await updateGuardian(guardianId, patch, { idempotencyKey: saveKey.current });
      loadSeq.current++; // 저장 전에 시작한 조회 응답은 이제 반영하지 않는다
      setDetail(updated);
      saveKey.current = null;
      sentFields.current = [];
      setEditing(false);
      setToast(GUARDIAN_SAVED_TOAST);
    } catch (e) {
      setSaveError(saveFailure(e).message);
    } finally {
      setSaving(false);
    }
  }

  async function confirmRevert() {
    // 저장 중에는 되돌리지 않는다: 저장 응답이 되돌리기 뒤 조회를 버리고 옛 상태를 남길 수 있다
    if (!revertTarget || saving || reverting) return;
    setRevertError(null);
    revertKey.current ??= newIdempotencyKey();
    setReverting(true);
    try {
      await revertRainbow(revertTarget.petId, { idempotencyKey: revertKey.current });
      revertKey.current = null;
      setRevertTarget(null);
      setToast(REVERTED_TOAST);
      await load(); // 조회가 끝날 때까지 reverting을 유지해 저장이 끼어들지 못하게 한다
    } catch (e) {
      setRevertError(saveFailure(e).message);
    } finally {
      setReverting(false);
    }
  }

  const errors = form && showErrors ? guardianFormErrors(form) : {};
  const nextLine = householdNextLine(detail.pets, todayKst());
  const responseText = responsePatternText(detail.responsePattern);

  return (
    <div className={styles.page}>
      {loadNotice}
      {leaveDialog}
      <header className={styles.header}>
        <h1 className={styles.title}>{g.name}</h1>
        <p className={styles.intro}>{GUARDIAN_COPY.subtitle}</p>
      </header>

      {g.tags.includes("NO_CONTACT") && <Notice tone="warning">{GUARDIAN_COPY.noContactNote}</Notice>}

      <section className={styles.card} aria-label="연락처">
        <div className={styles.cardHeader}>
          <h2 className={styles.sectionTitle}>연락처 · 주의 태그</h2>
          {!editing && <Button variant="secondary" size="sm" onClick={startEdit}>수정</Button>}
        </div>

        {editing && form ? (
          <form className={styles.editForm} onSubmit={(event) => { event.preventDefault(); void save(); }} noValidate>
            <div className={styles.grid}>
              <TextField label="보호자 이름" required value={form.name} maxLength={30} error={errors.name}
                onChange={(name) => setForm({ ...form, name })} />
              <TextField label="전화번호" required type="tel" value={form.phone} error={errors.phone}
                hint={GUARDIAN_COPY.phoneChangeNote} placeholder={PHONE_PLACEHOLDER}
                onChange={(phone) => setForm({ ...form, phone })} />
              <TextField label="보조 연락처" type="tel" value={form.subPhone} error={errors.subPhone}
                placeholder={PHONE_PLACEHOLDER}
                onChange={(subPhone) => setForm({ ...form, subPhone })} />
              <SegmentedControl label="선호 연락 방법"
                options={[{ value: "", label: "선택 안 함" }, { value: "PHONE", label: "전화" }, { value: "SMS", label: "문자" }]}
                value={form.preferredContact}
                onChange={(preferredContact) => setForm({ ...form, preferredContact })} />
            </div>
            <div className={styles.tags}>
              {TAG_ORDER.map((tag) => (
                <span key={tag} className={styles.tagPick}>
                  <Checkbox label={TAG_LABELS[tag]} checked={form.tags.includes(tag)}
                    onChange={() => setForm({ ...form, tags: toggleTag(form.tags, tag) })} />
                </span>
              ))}
            </div>
            {form.tags.includes("NO_CONTACT") && <p className={styles.hint}>{GUARDIAN_COPY.noContactNote}</p>}
            {form.tags.includes("CONTACT_TIME") && (
              <TextField label="연락 선호 시간" value={form.contactTimeNote} maxLength={CONTACT_TIME_NOTE_MAX}
                onChange={(contactTimeNote) => setForm({ ...form, contactTimeNote })} />
            )}
            {saveError && <Notice tone="danger">{saveError}</Notice>}
            <div className={styles.actions}>
              <Button variant="ghost" onClick={() => confirmLeave(() => setEditing(false))} disabled={saving}>취소</Button>
              <Button type="submit" loading={saving} disabled={reverting}>저장</Button>
            </div>
          </form>
        ) : (
          <>
            <dl className={styles.rows}>
              <dt>전화번호</dt>
              <dd>
                {formatPhone(g.phone)} · 마지막 확인 {g.phoneCheckedAt}
                {g.phoneStatus === "WRONG" && <> <Badge tone="danger">번호 오류</Badge></>}
              </dd>
              <dt>보조 연락처</dt>
              <dd>{g.subPhone ? formatPhone(normalizePhone(g.subPhone)) : "-"}</dd>
              <dt>선호 연락 방법</dt>
              <dd>{g.preferredContact ? PREFERRED_LABEL[g.preferredContact] : "-"}</dd>
              <dt>동의</dt>
              <dd>개인정보 {g.privacyAgreed ? "동의" : "미동의"} · 안내 문자 {g.smsAgreed ? "동의" : "미동의"}</dd>
              <dt>등록</dt>
              <dd>{g.createdAt.slice(0, 10)} · {g.createdByName ?? "-"}</dd>
              <dt>주의 태그</dt>
              <dd>
                <span className={styles.tags}>
                  {g.tags.length === 0 && "-"}
                  {g.tags.map((t) => (
                    <Badge key={t} tone={t === "NO_CONTACT" ? "danger" : "warning"}>{TAG_LABELS[t]}</Badge>
                  ))}
                </span>
                {g.contactTimeNote && <> {g.contactTimeNote}</>}
              </dd>
            </dl>
            {responseText && (
              <p className={styles.responsePattern}>
                <strong>{responseText}</strong>
                <span className={styles.hint}> {RESPONSE_PATTERN_NOTE}</span>
              </p>
            )}
          </>
        )}
      </section>

      <section className={styles.pets} aria-label="같은 집 아이">
        <h2 className={styles.sectionTitle}>같은 집 아이</h2>
        {nextLine && <p className={styles.householdNext}>{nextLine}</p>}
        <div className={styles.petGrid}>
          {detail.pets.map((p) => (
            <PetCard key={p.petId} pet={p} isAdmin={isAdmin} revertDisabled={saving} onRevert={() => { setRevertError(null); setRevertTarget(p); }} />
          ))}
        </div>
        {revertTarget && (
          <Notice tone="warning" actions={
            <>
              <Button variant="ghost" size="sm" onClick={() => setRevertTarget(null)}>취소</Button>
              <Button size="sm" onClick={confirmRevert} disabled={saving || reverting}>되돌리기</Button>
            </>
          }>
            {revertConfirmMessage(revertTarget.name)}
            {revertError && <div role="alert">{revertError}</div>}
          </Notice>
        )}
      </section>

      <ContactHistoryTable guardianId={guardianId} />

      {toast && <Toast message={toast} onClose={closeToast} />}
    </div>
  );
}

function PetCard({ pet, isAdmin, revertDisabled, onRevert }: {
  pet: GuardianDetailPet;
  isAdmin: boolean;
  revertDisabled: boolean;
  onRevert: () => void;
}) {
  const rainbow = pet.status === "RAINBOW";
  const next = pet.nextSchedule;
  // 보류 중일 때만 보인다. 무지개다리 아이는 이미 연락 대상에서 빠져 보류가 남아도 숨긴다 (#252, SCR-S06-02)
  const heldUntil = !rainbow && isHeld(pet.contactHoldUntil, todayKst()) ? pet.contactHoldUntil : null;
  return (
    <div className={`${styles.petCard} ${rainbow ? styles.petRainbow : ""}`}>
      <div className={styles.petHead}>
        <span className={styles.petName}>{pet.name}</span>
        {rainbow ? <Badge>무지개다리</Badge> : <Badge tone="success">재방문 관리 중</Badge>}
        {heldUntil && <Badge tone="warning">연락 보류</Badge>}
        {heldUntil && <span className={styles.petMeta}>{holdLabel(heldUntil)}</span>}
      </div>
      <div className={styles.petMetaSub}>
        {pet.breedName} · {pet.coatTypeName} · {pet.birthDate}{pet.birthDateEstimated && " (추정)"}
      </div>
      {!rainbow && (
        <div className={styles.petMeta}>
          다음 예정:{" "}
          {next
            ? `${next.serviceType === "VACCINE" ? (next.vaccineTypeName ?? "접종") : "미용"} ${next.dueDate}${next.missed ? " · 누락" : ""}`
            : "-"}
        </div>
      )}
      {rainbow &&
        (isAdmin ? (
          <div><Button variant="secondary" size="sm" onClick={onRevert} disabled={revertDisabled}>무지개다리 표시 되돌리기</Button></div>
        ) : (
          <p className={styles.hint}>{GUARDIAN_COPY.rainbowAdminOnly}</p>
        ))}
      <div className={styles.petFoot}><Link href={`/pets/${pet.petId}`} className={styles.petLink}>아이 상세 →</Link></div>
    </div>
  );
}
