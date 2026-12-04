"use client";

import { useEffect, useId, useRef, useState } from "react";
import { Button } from "@/components/ui/Button";
import { Checkbox } from "@/components/ui/Checkbox";
import { Notice } from "@/components/ui/Notice";
import { Select } from "@/components/ui/Select";
import { TextField } from "@/components/ui/TextField";
import fieldStyles from "@/components/ui/Field.module.css";
import { ApiError, LOAD_FAILED_MESSAGE, newIdempotencyKey } from "@/lib/api/client";
import { saveFailure } from "@/lib/api/failure";
import { fetchPetDetail, type PetDetailResponse } from "@/lib/api/pet";
import {
  fetchBreeds,
  fetchCoatTypes,
  updatePetProfile,
  deletePetPhoto,
  uploadPetPhoto,
  type BreedOption,
  type CoatTypeOption,
  type PetProfilePatch,
} from "@/lib/api/customer";
import {
  GUARDIAN_COPY,
  INSURANCE_OPTIONS,
  INSURANCE_UNKNOWN_LABEL,
  PET_SAVED_TOAST,
  PHOTO_ACCEPT,
  PHOTO_COPY,
  PHOTO_UPLOAD_FAILED,
  REGISTRATION_NO_MAX,
  insuranceFromSelect,
  insuranceToSelect,
  parseWeight,
  patchLanded,
  photoProblem,
  registrationNoChange,
} from "./guardianRules";
import { useLeaveConfirm } from "@/lib/hooks/useLeaveConfirm";

export interface PetProfileValues {
  petId: number;
  name: string;
  birthDate: string;
  breedId: number;
  coatTypeId: number;
  /** 품종 선택지를 이 동물 종류로 거른다. 종류는 프로필 수정으로 바꾸지 않는다 (#414) */
  species: string;
  weightKg: number | null;
  registrationNo: string | null;
  hasPetInsurance: boolean | null;
  photoUrl: string | null;
}

/** 아이 상세 응답에서 폼이 쓰는 값만 뽑는다 (S-07 카드 · 응답 유실 뒤 다시 읽기가 같이 쓴다) */
export function toProfileValues(pet: PetDetailResponse["pet"]): PetProfileValues {
  return { petId: pet.petId, name: pet.name, birthDate: pet.birthDate, breedId: pet.breed.id,
    coatTypeId: pet.coatType.id, species: pet.species, weightKg: pet.weightKg, registrationNo: pet.registrationNo,
    hasPetInsurance: pet.hasPetInsurance, photoUrl: pet.photoUrl };
}

// S-07 아이 프로필 수정 폼 (#151, FR-CUS-008). #149의 pets/[id] 프로필 카드의 [수정] 버튼이 이 폼을 연다 (붙이는 일은 #149 머지 뒤).
// 바뀐 칸만 보낸다. 생년월일 · 품종 · 털 유형이 바뀌면 서버가 '프로필 바뀜' 이벤트로 예정일을 다시 계산한다 (POL-REG-009).
// 선택 항목 등록번호 · 펫보험 · 사진도 여기서 채운다 (#169, FR-CUS-004, 화면 설계 SCR-S07-02). 사진은 프로필 저장 뒤 따로 올린다
// (POST /api/pets/{id}/photo). 보호자가 사진을 거절하면 고르지 않으면 된다 (POL-REG-007).
export function PetProfileForm({
  pet,
  onSaved,
  onCancel,
}: {
  pet: PetProfileValues;
  /** 저장이 끝나면 정책 4-2 토스트 문구를 넘긴다 */
  onSaved: (toastMessage: string) => void;
  onCancel: () => void;
}) {
  const [name, setName] = useState(pet.name);
  const [birthDate, setBirthDate] = useState(pet.birthDate);
  const [birthTouched, setBirthTouched] = useState(false);
  const [breedId, setBreedId] = useState(String(pet.breedId));
  const [coatTypeId, setCoatTypeId] = useState(String(pet.coatTypeId));
  const [weight, setWeight] = useState(pet.weightKg === null ? "" : String(pet.weightKg));
  const [registrationNo, setRegistrationNo] = useState(pet.registrationNo ?? "");
  const [insurance, setInsurance] = useState(insuranceToSelect(pet.hasPetInsurance));
  const [photo, setPhoto] = useState<File | null>(null);
  // 사진만 지우기 (#333). [저장]을 누를 때 지운다: 저장 버튼이 확인 역할을 한다
  const [removePhoto, setRemovePhoto] = useState(false);
  const [breeds, setBreeds] = useState<BreedOption[]>([]);
  const [coatTypes, setCoatTypes] = useState<CoatTypeOption[]>([]);
  const [showErrors, setShowErrors] = useState(false);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [photoError, setPhotoError] = useState<string | null>(null);
  const photoId = useId();
  const key = useRef<string | null>(null);
  const keyBody = useRef<string | null>(null);
  // 비교 기준: 프로필 저장이 성공하면 저장한 값으로 옮긴다. 사진만 실패한 뒤 다시 저장할 때
  // 이미 저장한 칸은 또 보내지 않고, 되돌린 칸은 마지막 저장값과 비교해 보낸다 (PR #283 리뷰)
  const base = useRef(pet);
  const savedOnce = useRef(false);
  // 프로필 응답을 잃어 서버 값을 모르는 동안 true. 다시 읽어야 다음 저장의 '바뀐 칸'을 고를 수 있다 (#322)
  const baseUnsure = useRef(false);
  // 응답을 잃은 프로필 저장. 다시 읽은 값으로 들어갔는지 보고 savedOnce를 정한다 (정책 4-2 '사진 올리기 실패')
  const lostSave = useRef<{ before: PetProfileValues; patch: PetProfilePatch } | null>(null);
  const photoKey = useRef<string | null>(null);

  useEffect(() => {
    Promise.all([fetchBreeds(), fetchCoatTypes()])
      .then(([b, c]) => {
        setBreeds(b);
        setCoatTypes(c);
      })
      .catch((e: unknown) => setError(e instanceof ApiError ? e.message : LOAD_FAILED_MESSAGE));
  }, []);

  const weightValue = parseWeight(weight);
  const errors = {
    name: name.trim() ? undefined : "아이 이름을(를) 입력해 주세요.",
    weight: weightValue === null ? "입력한 값을 확인해 주세요." : undefined,
  };

  /** 비교 기준을 서버 값으로 다시 읽는다. 실패하면 기준을 모르는 채로 둔다. 손대지 않은 칸을 새 값으로 맞췄으면 rebased */
  // shortcut: 응답을 잃은 저장이 서버에서 다시 읽기보다 늦게 끝나면 기준이 옛 값일 수 있다 (CodeRabbit, 아주 좁은 틈). 실제로 생기면 저장 응답에 버전을 실어 확인한다
  async function refreshBase(): Promise<{ ok: boolean; rebased: boolean }> {
    try {
      const old = base.current;
      const next = toProfileValues((await fetchPetDetail(pet.petId)).pet);
      base.current = next;
      baseUnsure.current = false;
      // 손대지 않은 칸(이전 기준과 같은 칸)은 새 서버 값으로 맞춘다. 그 사이 다른 직원이 고친 칸을 옛 값으로 덮지 않게 (CodeRabbit, #322)
      let rebased = false;
      // 저장할 때 값(draft, 이 렌더의 값)이 이전 기준과 같고 서버 값이 달라졌으면 맞춘다.
      // 기다리는 동안 사용자가 고치거나 되돌린 칸(지금 값 ≠ draft)은 그대로 둔다 (CodeRabbit, #322)
      const follow = (draft: string, from: string, to: string) => {
        if (draft !== from || from === to) return (cur: string) => cur;
        rebased = true;
        return (cur: string) => (cur === draft ? to : cur);
      };
      setName(follow(name, old.name, next.name));
      setBirthDate(follow(birthDate, old.birthDate, next.birthDate));
      setBreedId(follow(breedId, String(old.breedId), String(next.breedId)));
      setCoatTypeId(follow(coatTypeId, String(old.coatTypeId), String(next.coatTypeId)));
      setWeight(follow(weight, old.weightKg === null ? "" : String(old.weightKg), next.weightKg === null ? "" : String(next.weightKg)));
      setRegistrationNo(follow(registrationNo, old.registrationNo ?? "", next.registrationNo ?? ""));
      setInsurance(follow(insurance, insuranceToSelect(old.hasPetInsurance), insuranceToSelect(next.hasPetInsurance)));
      const lost = lostSave.current;
      if (lost && patchLanded(lost.before, lost.patch, base.current)) savedOnce.current = true;
      lostSave.current = null;
      return { ok: true, rebased };
    } catch {
      baseUnsure.current = true;
      return { ok: false, rebased: false };
    }
  }

  async function save() {
    setShowErrors(true);
    if (errors.name || errors.weight || saving) return;
    // 지난번 다시 읽기가 실패했으면 지금 다시 읽는다. 모르는 기준으로 '변경 없음'이라 닫지 않는다
    if (baseUnsure.current) {
      setSaving(true);
      const { ok, rebased } = await refreshBase();
      setSaving(false);
      if (!ok) {
        setError(LOAD_FAILED_MESSAGE);
        return;
      }
      // 칸을 새 서버 값으로 맞췄으면 이번 저장은 멈춘다. 아래 '바뀐 칸' 계산은 아직 이 렌더의 옛 값을 보므로, 바뀐 화면을 보고 다시 저장한다
      if (rebased) return;
    }
    const patch: PetProfilePatch = {};
    const b = base.current;
    if (name.trim() !== b.name) patch.name = name.trim();
    // 같은 날짜라도 직접 입력했으면 보낸다: 서버가 '추정' 표시를 뗀다 (실제 생년월일 확인)
    if (birthDate && (birthDate !== b.birthDate || birthTouched)) patch.birthDate = birthDate;
    if (Number(breedId) !== b.breedId) patch.breedId = Number(breedId);
    if (Number(coatTypeId) !== b.coatTypeId) patch.coatTypeId = Number(coatTypeId);
    if (typeof weightValue === "number" && weightValue !== b.weightKg) patch.weightKg = weightValue;
    const reg = registrationNoChange(b.registrationNo, registrationNo);
    if (reg !== undefined) patch.registrationNo = reg;
    const ins = insuranceFromSelect(insurance);
    if (ins !== b.hasPetInsurance) patch.hasPetInsurance = ins;
    const body = JSON.stringify(patch);
    const sendPatch = Object.keys(patch).length > 0;
    if (!sendPatch && !photo && !removePhoto) {
      if (!savedOnce.current) onCancel();
      else onSaved(PET_SAVED_TOAST);
      return;
    }
    setSaving(true);
    setError(null);
    setPhotoError(null);
    let step: "profile" | "photo" | "remove" = "profile";
    try {
      if (sendPatch) {
        // 응답을 잃은 뒤 내용을 고쳐 다시 보내면 옛 응답이 돌아오지 않게, 본문이 바뀌면 키를 새로 만든다
        if (key.current === null || keyBody.current !== body) {
          key.current = newIdempotencyKey();
          keyBody.current = body;
        }
        await updatePetProfile(pet.petId, patch, { idempotencyKey: key.current });
        key.current = null;
        base.current = { ...b, ...patch };
        savedOnce.current = true;
        setBirthTouched(false);
      }
      if (photo) {
        step = "photo";
        photoKey.current ??= newIdempotencyKey();
        await uploadPetPhoto(pet.petId, photo, { idempotencyKey: photoKey.current });
        photoKey.current = null;
      }
      if (removePhoto && !photo) {
        step = "remove";
        await deletePetPhoto(pet.petId);
        setRemovePhoto(false);
      }
      onSaved(PET_SAVED_TOAST);
    } catch (e) {
      const failure = saveFailure(e);
      // 사진 실패는 사진 칸 아래에 (정책 4-2, #347). 프로필이 저장된 뒤 네트워크 · 서버 오류면 '사진 올리기 실패'.
      // 사진만 바꾼 저장이면 저장된 아이 정보가 없어 공통 문구. 서버가 값으로 거절하면 서버 문구('입력한 값을 확인해 주세요.')
      // 지우기 실패는 '올리지 못했습니다'가 아니라 공통 문구로 사진 칸 아래에 (#333)
      if (step === "remove") setPhotoError(failure.message);
      else if (step === "photo") setPhotoError(failure.retry && savedOnce.current ? PHOTO_UPLOAD_FAILED : failure.message);
      else setError(failure.message);
      // 프로필 응답을 잃으면 서버에 저장됐을 수 있다. 비교 기준을 서버 값으로 다시 읽어, 되돌린 칸이 '변경 없음'으로 빠지지 않게 한다
      // 끝날 때까지 saving을 유지해 다음 저장을 막는다
      if (step === "profile" && failure.retry) {
        lostSave.current = { before: b, patch };
        await refreshBase();
      }
    } finally {
      setSaving(false);
    }
  }

  // 처음 값에서 바뀐 칸이 있으면 나가기 경고 (FR-COM-003, #184).
  // 생년월일은 같은 날짜로 되돌려도 직접 입력했으면 저장 대상(추정 표시를 뗌)이라 바뀐 것으로 본다.
  // 저장 중에도 경고를 둔다: 실패하면 입력이 남아야 한다. 성공하면 부르는 쪽이 폼을 닫는다.
  const dirty =
    name !== pet.name ||
    birthDate !== pet.birthDate ||
    (birthTouched && Boolean(birthDate)) ||
    breedId !== String(pet.breedId) ||
    coatTypeId !== String(pet.coatTypeId) ||
    weight !== (pet.weightKg === null ? "" : String(pet.weightKg)) ||
    registrationNo !== (pet.registrationNo ?? "") ||
    insurance !== insuranceToSelect(pet.hasPetInsurance) ||
    photo !== null ||
    removePhoto;
  const { leaveDialog, confirmLeave } = useLeaveConfirm(dirty);

  return (
    <form onSubmit={(event) => { event.preventDefault(); void save(); }}>
      {leaveDialog}
      <p>{GUARDIAN_COPY.petProfileNote}</p>
      <TextField label="아이 이름" required value={name} maxLength={30} onChange={setName}
        error={showErrors ? errors.name : undefined} />
      <TextField label="생년월일" type="date" value={birthDate} onChange={(v) => { setBirthDate(v); setBirthTouched(true); }} />
      <Select label="품종" required value={breedId} onChange={setBreedId}
        options={breeds.filter((b) => b.species === pet.species).map((b) => ({ value: String(b.breedId), label: b.name }))} />
      <Select label="털 유형" required value={coatTypeId} onChange={setCoatTypeId}
        options={coatTypes.map((c) => ({ value: String(c.coatTypeId), label: c.name }))} />
      <TextField label="체중(kg)" value={weight} onChange={setWeight} placeholder="예) 4.5"
        error={showErrors ? errors.weight : undefined} />
      <TextField label="등록번호" value={registrationNo} maxLength={REGISTRATION_NO_MAX} onChange={setRegistrationNo} />
      <Select label="펫보험" value={insurance} onChange={setInsurance} placeholder={INSURANCE_UNKNOWN_LABEL}
        options={INSURANCE_OPTIONS} />
      <div className={fieldStyles.field}>
        <label htmlFor={photoId} className={fieldStyles.label}>사진</label>
        {pet.photoUrl && (
          // 로그인 쿠키가 있어야 받는 주소라 next/image 최적화를 거치지 않는다
          // eslint-disable-next-line @next/next/no-img-element
          <img src={pet.photoUrl} alt={`${pet.name} 사진`} width={120} />
        )}
        <input id={photoId} type="file" accept={PHOTO_ACCEPT} disabled={saving} aria-invalid={photoError ? true : undefined}
          aria-describedby={photoError ? `${photoId}-error` : undefined}
          onChange={(event) => {
            const file = event.target.files?.[0] ?? null;
            photoKey.current = null;
            // JPG · PNG · 50MB를 먼저 본다. 이유별 문구로 사진 칸 아래에 (POL-REG-007, 정책 4-2, #322 · #405)
            const problem = file ? photoProblem(file) : null;
            if (problem) {
              event.target.value = "";
              setPhoto(null);
              setPhotoError(problem);
              return;
            }
            setPhoto(file);
            // 새 사진을 고르면 바꾸기가 먼저: 지우기 체크를 푼다 (PR #531 리뷰)
            if (file) setRemovePhoto(false);
            setPhotoError(null);
          }} />
        {pet.photoUrl && !removePhoto && <p className={fieldStyles.hint}>{PHOTO_COPY.replaceHint}</p>}
        {pet.photoUrl && (
          <>
            <Checkbox label={PHOTO_COPY.deleteLabel} checked={removePhoto} disabled={saving || photo !== null}
              onChange={setRemovePhoto} />
            {removePhoto && <p className={fieldStyles.hint}>{PHOTO_COPY.deleteHint}</p>}
          </>
        )}
        {photoError && <p id={`${photoId}-error`} className={fieldStyles.error}>{photoError}</p>}
      </div>
      {error && <Notice tone="danger">{error}</Notice>}
      <Button variant="ghost" onClick={() => confirmLeave(onCancel)} disabled={saving}>취소</Button>
      <Button type="submit" loading={saving}>저장</Button>
    </form>
  );
}
