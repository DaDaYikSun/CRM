"use client";

import { useEffect, useRef, useState } from "react";
import { useRouter } from "next/navigation";
import { Button } from "@/components/ui/Button";
import { Checkbox } from "@/components/ui/Checkbox";
import { Notice } from "@/components/ui/Notice";
import { SegmentedControl } from "@/components/ui/SegmentedControl";
import { Select } from "@/components/ui/Select";
import { TextField } from "@/components/ui/TextField";
import { ApiError, LOAD_FAILED_MESSAGE, newIdempotencyKey, SAVE_FAILED_MESSAGE } from "@/lib/api/client";
import { isTransient } from "@/lib/api/failure";
import {
  addPetToGuardian,
  checkPhone,
  fetchBreeds,
  fetchCoatTypes,
  registerGuardian,
  type BreedOption,
  type CoatTypeOption,
  type PhoneCheckResult,
  type Species,
} from "@/lib/api/customer";
import { todayKst } from "@/lib/utils/date";
import { normalizePhone, PHONE_PLACEHOLDER } from "@/lib/utils/phone";
import {
  EMPTY_FORM,
  PHONE_CHECK_FAILED,
  REGISTER_COPY,
  REQUIRED_LABELS,
  SPECIES_LABEL,
  SPECIES_OTHER_MAX,
  VALUE_CHECK_MESSAGE,
  birthInvalid,
  breedsFor,
  canSave,
  defaultCoatTypeFor,
  duplicateWarning,
  fieldFromServer,
  missingFields,
  requiredMessage,
  shouldCheckPhone,
  toPetInput,
  toRegisterInput,
  type AgeUnit,
  type RegisterFormState,
  type RegisterMode,
  type RequiredField,
} from "./registerRules";
import styles from "./RegisterForm.module.css";
import { useLeaveConfirm } from "@/lib/hooks/useLeaveConfirm";

const PHONE_CHECK_DELAY_MS = 400;

/** 등록 저장 결과: 새 보호자면 서버가 준 보호자, 있는 보호자에 아이 추가면 그 보호자 */
type Saved = { guardianId: number; petId: number };

// S-08 보호자 · 아이 등록 (#145, FR-CUS-001 · 002). 관리자 · 데스크만 쓴다 (POL-ACC-011, 서버도 막는다).
export function RegisterForm({ initial }: { initial?: Partial<RegisterFormState> } = {}) {
  const router = useRouter();
  const [form, setForm] = useState<RegisterFormState>({ ...EMPTY_FORM, ...initial });
  // 검색에서 넘어온 값으로 채운 처음 폼. 이것이나 빈 폼([새로 등록] 뒤)과 같으면 입력한 것이 없다 (나가기 경고, #184)
  const [startForm] = useState(() => JSON.stringify({ ...EMPTY_FORM, ...initial }));
  const [mode, setMode] = useState<RegisterMode>({ kind: "new" });
  const [touched, setTouched] = useState<Set<RequiredField>>(new Set());
  const [serverErrors, setServerErrors] = useState<Partial<Record<RequiredField, string>>>({});

  const [breeds, setBreeds] = useState<BreedOption[]>([]);
  const [coatTypes, setCoatTypes] = useState<CoatTypeOption[]>([]);
  const [optionsError, setOptionsError] = useState<string | null>(null);

  const [phoneMatches, setPhoneMatches] = useState<PhoneCheckResult | null>(null);
  const [phoneCheckFailed, setPhoneCheckFailed] = useState(false);
  /** [그래도 새로 등록]을 누른 번호. 같은 번호면 경고를 다시 띄우지 않는다 */
  const [acceptedPhone, setAcceptedPhone] = useState<string | null>(null);

  const [saving, setSaving] = useState(false);
  const [saveError, setSaveError] = useState<string | null>(null);
  const [saved, setSaved] = useState(false);

  // 폼 하나에 저장 키 하나. 저장이 성공할 때까지 입력을 고쳐도 같은 키 (K15, frontend/README.md). 응답만 잃은 뒤 고쳐 다시 보내면
  // 서버가 409 IDEMPOTENCY_BODY_CHANGED로 막아 두 번 등록되지 않는다 (#475, #635). 입력 오류(4xx)는 서버가 기억하지 않아 같은 키로 다시 보내도 된다
  const idempotencyKey = useRef<string | null>(null);
  // 이 키로 보냈는데 응답을 잃은(네트워크 · 서버 오류) 요청. 409 뒤에는 이것을 같은 키 · 같은 본문으로 다시 보내 서버가 기억한
  // 처음 저장 결과(보호자 · 아이)를 받는다. 번호로 찾으면 고친 번호나 같은 번호의 다른 보호자로 갈 수 있다 (PR #656 리뷰)
  // target은 보낸 주소: 서버는 키를 주소마다 따로 기억하니, 409가 온 주소의 요청만 다시 보낸다. 다른 주소의 것을 보내면
  // 서버가 처음 보는 요청으로 받아 새로 만든다 (새 보호자 ↔ 있는 보호자에 아이 추가를 오간 경우, PR #656 리뷰)
  const lostSends = useRef<Array<{ target: string; send: () => Promise<Saved> }>>([]);

  useEffect(() => {
    Promise.all([fetchBreeds(), fetchCoatTypes()])
      .then(([b, c]) => {
        setBreeds(b);
        setCoatTypes(c);
      })
      .catch((error: unknown) => setOptionsError(error instanceof ApiError ? error.message : LOAD_FAILED_MESSAGE));
  }, []);

  // 전화번호를 다 넣으면 바로 같은 번호를 확인한다 (POL-REG-005)
  const phoneDigits = normalizePhone(form.phone);
  useEffect(() => {
    setPhoneMatches(null);
    setPhoneCheckFailed(false);
    if (mode.kind !== "new" || !shouldCheckPhone(phoneDigits)) return;
    let stale = false;
    const timer = setTimeout(() => {
      checkPhone(phoneDigits)
        .then((result) => {
          if (!stale) setPhoneMatches(result);
        })
        .catch((error: unknown) => {
          // 확인을 못 해도 등록은 막지 않는다. 권한 없음은 알리고, 그 밖은 번호 칸 아래에 안내한다 (POL-ACC-011, POL-REG-005)
          if (stale) return;
          if (error instanceof ApiError && error.code === "FORBIDDEN") setSaveError(error.message);
          else setPhoneCheckFailed(true);
        });
    }, PHONE_CHECK_DELAY_MS);
    return () => {
      stale = true;
      clearTimeout(timer);
    };
  }, [phoneDigits, mode.kind]);

  function update<K extends keyof RegisterFormState>(key: K, value: RegisterFormState[K], field?: RequiredField) {
    setForm((prev) => ({ ...prev, [key]: value }));
    if (field) {
      setServerErrors((prev) => ({ ...prev, [field]: undefined }));
    }
  }

  function touch(field: RequiredField) {
    setTouched((prev) => new Set(prev).add(field));
  }

  function selectSpecies(species: Species) {
    if (species === form.species) return;
    update("species", species, "speciesOther");
    update("breedId", "", "breedId");
  }

  function selectBreed(breedId: string) {
    update("breedId", breedId, "breedId");
    const coat = defaultCoatTypeFor(breeds, breedId);
    if (coat !== null) update("coatTypeId", coat, "coatTypeId");
  }

  const missing = new Set(missingFields(form, mode));

  function errorOf(field: RequiredField): string | undefined {
    if (serverErrors[field]) return serverErrors[field];
    if (touched.has(field) && missing.has(field)) return requiredMessage(REQUIRED_LABELS[field]);
    if (field === "birth" && birthInvalid(form)) return VALUE_CHECK_MESSAGE;
    return undefined;
  }

  async function save() {
    // 저장이 끝나 이동 중이면 다시 보내지 않는다 (키를 비워 새 등록이 되므로, K15)
    if (!canSave(form, mode) || saving || saved) return;
    idempotencyKey.current ??= newIdempotencyKey();
    const options = { idempotencyKey: idempotencyKey.current };
    let send: () => Promise<Saved>;
    const target = mode.kind === "existing" ? `guardians/${mode.guardianId}/pets` : "guardians";
    if (mode.kind === "existing") {
      const guardianId = mode.guardianId;
      const input = toPetInput(form);
      send = () => addPetToGuardian(guardianId, input, options).then((r) => ({ guardianId, petId: r.petId }));
    } else {
      const input = toRegisterInput(form);
      send = () => registerGuardian(input, options);
    }
    setSaving(true);
    setSaveError(null);
    try {
      const { petId } = await send();
      idempotencyKey.current = null;
      lostSends.current = [];
      setSaved(true);
      // 저장 → 새 아이 S-07 (SCR-S08-07). 토스트 · 저장 뒤 문구는 S-07에서 띄운다 (RegisteredNotice)
      router.push(`/pets/${petId}?registered=1`);
    } catch (error) {
      if (error instanceof ApiError && error.code === "IDEMPOTENCY_BODY_CHANGED") {
        // 처음 등록이 이미 끝났다 (응답만 잃음). 고친 입력은 보내지 않고, 응답을 잃은 요청을 같은 키로 다시 보내 서버가 기억한
        // 결과를 받아 그 보호자 상세를 새로 불러와 보인 뒤 알린다 (API 설계 1-2 409)
        let first: Saved | null = null;
        for (const lost of lostSends.current.filter((l) => l.target === target)) {
          first = await lost.send().catch(() => null);
          if (first) break;
        }
        if (first) {
          setSaved(true);
          setServerErrors({});
          router.push(`/guardians/${first.guardianId}?resaved=1`);
          return;
        }
        // 처음 결과를 받지 못했다 (다시 끊김 등). 저장 실패로 두고 [다시 시도]를 남긴다: 같은 키라 다시 409 → 다시 받아 본다
        setSaveError(SAVE_FAILED_MESSAGE);
        return;
      }
      if (isTransient(error)) lostSends.current.push({ target, send });
      if (error instanceof ApiError) {
        const next: Partial<Record<RequiredField, string>> = {};
        for (const f of error.fields) {
          const field = fieldFromServer(f.field);
          if (field && !next[field]) next[field] = f.message;
        }
        setServerErrors(next);
        setSaveError(error.message);
      } else {
        setSaveError(String(error));
      }
    } finally {
      setSaving(false);
    }
  }

  // 저장 전에 하나라도 입력했으면 나가기 경고 (FR-COM-003, #184). 저장이 끝나면(saved) 경고하지 않는다
  const dirty = !saved && (mode.kind === "existing" || JSON.stringify(form) !== startForm && JSON.stringify(form) !== JSON.stringify(EMPTY_FORM));
  const { leaveDialog, confirmLeave } = useLeaveConfirm(dirty);

  const showDuplicate =
    mode.kind === "new" && phoneMatches?.exists === true && acceptedPhone !== phoneDigits;

  return (
    <div className={styles.page}>
      {leaveDialog}
      <header className={styles.header}>
        <h1 className={styles.title}>보호자 · 아이 등록</h1>
        <p className={styles.intro}>{REGISTER_COPY.intro}</p>
      </header>

      <form
        className={styles.form}
        onSubmit={(event) => {
          event.preventDefault();
          void save();
        }}
      >
        {optionsError && <Notice tone="danger">{optionsError}</Notice>}

        <section className={styles.card} aria-labelledby="register-guardian">
          <h2 id="register-guardian" className={styles.sectionTitle}>
            보호자
          </h2>
          {mode.kind === "existing" ? (
            <Notice
              tone="info"
              actions={
                <Button variant="secondary" size="sm" onClick={() => {
                  setAcceptedPhone(phoneDigits);
                  setMode({ kind: "new" });
                }}>
                  그래도 새로 등록
                </Button>
              }
            >
              <p className={styles.noticeText}>{duplicateWarning(mode.guardianName, mode.petCount)}</p>
            </Notice>
          ) : null}
          <div className={styles.grid}>
            <TextField
              label={REQUIRED_LABELS.phone}
              required
              type="tel"
              value={form.phone}
              onChange={(v) => update("phone", v, "phone")}
              onBlur={() => touch("phone")}
              error={mode.kind === "new" ? errorOf("phone") : undefined}
              hint={mode.kind === "new" && phoneCheckFailed ? PHONE_CHECK_FAILED : undefined}
              autoComplete="off"
              maxLength={13}
              placeholder={PHONE_PLACEHOLDER}
              disabled={mode.kind === "existing"}
            />
            <TextField
              label={REQUIRED_LABELS.guardianName}
              required
              value={mode.kind === "existing" ? mode.guardianName : form.guardianName}
              onChange={(v) => update("guardianName", v, "guardianName")}
              onBlur={() => touch("guardianName")}
              error={mode.kind === "new" ? errorOf("guardianName") : undefined}
              maxLength={30}
              disabled={mode.kind === "existing"}
            />
          </div>
          {showDuplicate && phoneMatches && (
            <Notice
              tone="warning"
              actions={
                <>
                  {phoneMatches.guardians.map((g) => (
                    <Button
                      key={g.guardianId}
                      size="sm"
                      onClick={() =>
                        setMode({ kind: "existing", guardianId: g.guardianId, guardianName: g.name, petCount: g.petCount })
                      }
                    >
                      {phoneMatches.guardians.length > 1 ? `${g.name} · 기존 보호자에 아이 추가` : "기존 보호자에 아이 추가"}
                    </Button>
                  ))}
                  <Button variant="secondary" size="sm" onClick={() => setAcceptedPhone(phoneDigits)}>
                    그래도 새로 등록
                  </Button>
                </>
              }
            >
              {phoneMatches.guardians.map((g) => (
                <p key={g.guardianId} className={styles.noticeText}>
                  {duplicateWarning(g.name, g.petCount)}
                </p>
              ))}
            </Notice>
          )}
        </section>

        <section className={styles.card} aria-labelledby="register-pet">
          <h2 id="register-pet" className={styles.sectionTitle}>
            아이
          </h2>
          <div className={styles.grid}>
            <TextField
              label={REQUIRED_LABELS.petName}
              required
              value={form.petName}
              onChange={(v) => update("petName", v, "petName")}
              onBlur={() => touch("petName")}
              error={errorOf("petName")}
              maxLength={30}
            />
            {/* 동물 종류 (#414). 바꾸면 그 종류 품종만 보이므로 고른 품종을 비운다 */}
            {/* 아이 이름 칸과 같은 높이 · 사각 표시 (#578). 공용 SegmentedControl 모양은 그대로 두고 이 화면에서만 맞춘다 */}
            <div className={styles.species}>
              <SegmentedControl<Species>
                label="동물 종류"
                options={(Object.keys(SPECIES_LABEL) as Species[]).map((s) => ({ value: s, label: SPECIES_LABEL[s] }))}
                value={form.species}
                onChange={selectSpecies}
              />
            </div>
            {form.species === "OTHER" && (
              <TextField
                label={REQUIRED_LABELS.speciesOther}
                required
                value={form.speciesOther}
                onChange={(v) => update("speciesOther", v, "speciesOther")}
                onBlur={() => touch("speciesOther")}
                error={errorOf("speciesOther")}
                maxLength={SPECIES_OTHER_MAX}
              />
            )}
          </div>

          <div className={styles.birth}>
            {form.birthUnknown ? (
              <div className={styles.approx}>
                <TextField
                  label="대략 나이"
                  required
                  type="number"
                  value={form.approxValue}
                  onChange={(v) => update("approxValue", v, "birth")}
                  onBlur={() => touch("birth")}
                  error={errorOf("birth")}
                />
                <SegmentedControl<AgeUnit>
                  label="대략 나이 단위"
                  options={[
                    { value: "months", label: "개월" },
                    { value: "years", label: "살" },
                  ]}
                  value={form.approxUnit}
                  onChange={(v) => update("approxUnit", v)}
                />
              </div>
            ) : (
              <TextField
                label={REQUIRED_LABELS.birth}
                required
                type="date"
                max={todayKst()}
                value={form.birthDate}
                onChange={(v) => update("birthDate", v, "birth")}
                onBlur={() => touch("birth")}
                error={errorOf("birth")}
              />
            )}
            <Checkbox
              label="생년월일 모름"
              checked={form.birthUnknown}
              onChange={(checked) => update("birthUnknown", checked, "birth")}
            />
            <p className={styles.hint}>{REGISTER_COPY.approxAge}</p>
          </div>

          <div className={styles.grid}>
            <Select
              label={REQUIRED_LABELS.breedId}
              required
              placeholder="선택"
              options={breedsFor(breeds, form.species).map((b) => ({ value: String(b.breedId), label: b.name }))}
              value={form.breedId}
              onChange={selectBreed}
              onBlur={() => touch("breedId")}
              error={errorOf("breedId")}
            />
            <Select
              label={REQUIRED_LABELS.coatTypeId}
              required
              placeholder="선택"
              options={coatTypes.map((c) => ({ value: String(c.coatTypeId), label: c.name }))}
              value={form.coatTypeId}
              onChange={(v) => update("coatTypeId", v, "coatTypeId")}
              onBlur={() => touch("coatTypeId")}
              error={errorOf("coatTypeId")}
            />
          </div>
          <p className={styles.hint}>{REGISTER_COPY.options}</p>
        </section>

        {mode.kind === "new" && (
          <section className={styles.card} aria-labelledby="register-consent">
            <h2 id="register-consent" className={styles.sectionTitle}>
              동의
            </h2>
            <Checkbox
              label="개인정보 수집·이용 동의"
              checked={form.privacyAgreed}
              onChange={(checked) => update("privacyAgreed", checked)}
            />
            <Checkbox
              label="안내 문자 수신 동의"
              checked={form.smsAgreed}
              onChange={(checked) => update("smsAgreed", checked)}
            />
            <p className={styles.hint}>{REGISTER_COPY.smsConsent}</p>
          </section>
        )}

        {saveError && (
          <Notice
            tone="danger"
            actions={
              // 이미 등록됨(409 IDEMPOTENCY_BODY_CHANGED)이면 다시 보내지 않는다: 정책 4-2 문구만 보인다 (#635)
              saved ? undefined : (
                <Button size="sm" variant="danger" onClick={() => void save()} disabled={!canSave(form, mode)}>
                  다시 시도
                </Button>
              )
            }
          >
            {saveError}
          </Notice>
        )}

        <div className={styles.actions}>
          <Button variant="secondary" onClick={() => confirmLeave(() => router.back())}>
            취소
          </Button>
          <Button type="submit" loading={saving} disabled={!canSave(form, mode) || saved}>
            저장
          </Button>
        </div>
      </form>
    </div>
  );
}
