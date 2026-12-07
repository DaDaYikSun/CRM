"use client";

import { useEffect, useRef, useState, type FormEvent } from "react";
import { Button } from "@/components/ui/Button";
import { Checkbox } from "@/components/ui/Checkbox";
import { ErrorState } from "@/components/ui/ErrorState";
import { Notice } from "@/components/ui/Notice";
import { Toast } from "@/components/ui/Toast";
import { ApiError } from "@/lib/api/client";
import {
  createBreed,
  listBreeds,
  listCoatTypes,
  updateBreed,
  updateCoatType,
  type BreedInput,
  type BreedItem,
  type CoatTypeInput,
  type CoatTypeItem,
} from "@/lib/api/admin";
import type { Species } from "@/lib/api/customer";
import { SPECIES_LABEL } from "@/features/customer/register/registerRules";
import { useQueryWithRetry } from "@/lib/hooks/useQueryWithRetry";
import { useSave } from "@/lib/hooks/useSave";
import { changedFields, mergeDrafts } from "./mergeDrafts";
import { toInt } from "./ruleForm";
import styles from "./AdminForm.module.css";

// B-03 기준값 · 선택지 중 선택지 부분 (#182, FR-ADM-005, POL-REG-002). 등록 화면에서 고르는 품종 · 털 유형.
// 지우지 않고 '사용'을 끄면 숨긴다. 이미 그 값을 쓰는 아이는 그대로다 (DB 설계 7장).
// 털 유형은 네 가지로 고정이라 추가하지 않는다 (POL-REG-002 · T1). 미용 기본 간격은 B-02 주기 규칙에서 바꾼다 (#175).
// 털 유형을 숨기면 그것을 기본으로 둔 품종의 기본 털 유형이 비워진다 (서버, PR #256 리뷰).

/** 정책 4-2 '선택지 저장 (B-03)' */
const SAVED = "선택지를 저장했습니다. 등록 화면에서 바로 고를 수 있습니다.";
/** 정책 4-2 '선택지 숨김 저장 (B-03)': 저장한 뒤 숨김 상태면 (숨기기, 숨긴 선택지의 이름 바꿈, #271) */
const HIDDEN_SAVED = "선택지를 숨겼습니다. 이미 고른 아이는 그대로 두고, 등록 화면 목록에서만 뺍니다.";

/** 저장한 뒤 보이는 상태면 '선택지 저장', 숨김 상태면 '선택지 숨김 저장' */
function savedToast(saved: { isActive: boolean }): string {
  return saved.isActive ? SAVED : HIDDEN_SAVED;
}

interface RowDraft {
  name: string;
  sortOrder: string;
  isActive: boolean;
  /** 품종만: 기본 털 유형 id, 없으면 "" */
  coat: string;
}

function breedDraft(b: BreedItem): RowDraft {
  return { name: b.name, sortOrder: String(b.sortOrder), isActive: b.isActive, coat: b.defaultCoatTypeId ? String(b.defaultCoatTypeId) : "" };
}

function coatDraft(c: CoatTypeItem): RowDraft {
  return { name: c.name, sortOrder: String(c.sortOrder), isActive: c.isActive, coat: "" };
}

function same(a: RowDraft | undefined, b: RowDraft): boolean {
  return !a || (a.name === b.name && a.sortOrder === b.sortOrder && a.isActive === b.isActive && a.coat === b.coat);
}

/** 이름이 비었거나 순서가 0 미만 정수가 아니면 저장 버튼을 끈다 (서버도 막는다) */
function rowInvalid(d: RowDraft): boolean {
  const sort = toInt(d.sortOrder);
  return d.name.trim() === "" || sort === null || Number.isNaN(sort) || sort < 0;
}

/** 저장 안 한 입력이 있는지 화면(B-03)에 알린다. 나가기 확인 창은 화면이 하나만 띄운다 (PR #256 리뷰) */
export function OptionSettings({ onDirtyChange }: { onDirtyChange: (dirty: boolean) => void }) {
  const breedQuery = useQueryWithRetry(listBreeds, []);
  const coatQuery = useQueryWithRetry(listCoatTypes, []);
  const breeds = breedQuery.data;
  const coats = coatQuery.data;

  const [breedDrafts, setBreedDrafts] = useState<Record<number, RowDraft>>({});
  const [coatDrafts, setCoatDrafts] = useState<Record<number, RowDraft>>({});
  const [newBreed, setNewBreed] = useState<{ name: string; coat: string; species: Species }>({ name: "", coat: "", species: "DOG" });
  const [toast, setToast] = useState<string | null>(null);
  const breedSave = useSave();
  // 품종 추가는 새로 만드는 저장(POST)이라 입력을 넘기지 않는다: 성공할 때까지 고쳐도 같은 키 (#635, PR #656 리뷰).
  // 고친 입력을 새 키로 보내면 응답만 잃은 첫 추가에 더해 품종이 하나 더 생긴다
  const breedAdd = useSave();
  const coatSave = useSave();

  // 다시 불러와도 다른 줄의 저장 안 한 입력은 남긴다 (PR #256 리뷰)
  const prevBreeds = useRef<BreedItem[] | null>(null);
  const prevCoats = useRef<CoatTypeItem[] | null>(null);
  // 마지막으로 받은 서버 값(저장 응답 포함). 표 · 바뀜 판단 · 보낼 칸 비교가 모두 이것을 쓴다 (PR #256 리뷰).
  // 다시 불러오기가 실패해(data = null)도, 다시 불러오기 전에 같은 줄을 또 저장해도 기준이 어긋나지 않는다
  const [breedBase, setBreedBase] = useState<BreedItem[]>([]);
  const [coatBase, setCoatBase] = useState<CoatTypeItem[]>([]);
  useEffect(() => {
    if (!breeds) return;
    const before = prevBreeds.current;
    setBreedDrafts((drafts) => mergeDrafts(before, breeds, drafts, (b) => b.breedId, breedDraft));
    prevBreeds.current = breeds;
    setBreedBase(breeds);
  }, [breeds]);
  useEffect(() => {
    if (!coats) return;
    const before = prevCoats.current;
    setCoatDrafts((drafts) => mergeDrafts(before, coats, drafts, (c) => c.coatTypeId, coatDraft));
    prevCoats.current = coats;
    setCoatBase(coats);
  }, [coats]);

  const dirty =
    breedBase.some((b) => !same(breedDrafts[b.breedId], breedDraft(b))) ||
    coatBase.some((c) => !same(coatDrafts[c.coatTypeId], coatDraft(c))) ||
    newBreed.name.trim() !== "" ||
    newBreed.coat !== ""; // 털 유형만 골라도 저장 안 한 입력
  useEffect(() => onDirtyChange(dirty), [dirty, onDirtyChange]);

  async function saveBreed(b: BreedItem) {
    const d = breedDrafts[b.breedId];
    // 바꾼 칸만 보낸다 (PR #256 리뷰)
    const ch = changedFields(d, breedDraft(b));
    const patch: BreedInput = {
      ...(ch.name !== undefined ? { name: d.name.trim() } : {}),
      ...(ch.sortOrder !== undefined ? { sortOrder: toInt(d.sortOrder) as number } : {}),
      ...(ch.isActive !== undefined ? { isActive: d.isActive } : {}),
      ...(ch.coat === undefined ? {} : d.coat ? { defaultCoatTypeId: Number(d.coat) } : { clearDefaultCoatType: true }),
    };
    const saved = await breedSave.save((key) => updateBreed(b.breedId, patch, { idempotencyKey: key }), patch);
    if (saved) {
      // 서버가 다듬은 값(앞뒤 공백 등)으로 줄을 맞춰 바뀜 상태가 남지 않게 (PR #256 리뷰)
      setBreedDrafts((all) => ({ ...all, [b.breedId]: breedDraft(saved) }));
      // 비교 기준도 저장한 값으로: 다시 불러오는 사이 이전 값으로 되돌려 쓴 입력을 '안 고친 줄'로 덮어쓰지 않게
      prevBreeds.current = (prevBreeds.current ?? []).map((x) => (x.breedId === saved.breedId ? saved : x));
      setBreedBase(prevBreeds.current);
      setToast(savedToast(saved));
      breedQuery.retry();
    }
  }

  async function addBreed(event: FormEvent) {
    event.preventDefault();
    const input: BreedInput = { species: newBreed.species, name: newBreed.name.trim(), ...(newBreed.coat ? { defaultCoatTypeId: Number(newBreed.coat) } : {}) };
    if (!input.name) return;
    const result = { alreadySaved: false };
    const created = await breedAdd.save((key) =>
      createBreed(input, { idempotencyKey: key }).catch((error: unknown) => {
        result.alreadySaved = error instanceof ApiError && error.code === "IDEMPOTENCY_BODY_CHANGED";
        throw error;
      }),
    );
    if (created) {
      setNewBreed((n) => ({ name: "", coat: "", species: n.species }));
      setToast(savedToast(created));
      breedQuery.retry();
    } else if (result.alreadySaved) {
      // 처음 추가가 이미 저장됐다 (응답만 잃음, 409). 서버 문구(정책 4-2)대로 목록을 새로 불러와 보이고, 입력을 비운다.
      // 다음 추가는 새 품종이니 새 키로
      setNewBreed((n) => ({ name: "", coat: "", species: n.species }));
      breedAdd.renewKey();
      breedQuery.retry();
    }
  }

  async function saveCoat(c: CoatTypeItem) {
    const d = coatDrafts[c.coatTypeId];
    const ch = changedFields(d, coatDraft(c));
    const patch: CoatTypeInput = {
      ...(ch.name !== undefined ? { name: d.name.trim() } : {}),
      ...(ch.sortOrder !== undefined ? { sortOrder: toInt(d.sortOrder) as number } : {}),
      ...(ch.isActive !== undefined ? { isActive: d.isActive } : {}),
    };
    const saved = await coatSave.save((key) => updateCoatType(c.coatTypeId, patch, { idempotencyKey: key }), patch);
    if (saved) {
      setCoatDrafts((all) => ({ ...all, [c.coatTypeId]: coatDraft(saved) }));
      prevCoats.current = (prevCoats.current ?? []).map((x) => (x.coatTypeId === saved.coatTypeId ? saved : x));
      setCoatBase(prevCoats.current);
      if (!saved.isActive) {
        // 서버가 이 털 유형을 기본으로 둔 품종의 기본값을 비웠다. 초안의 털 유형 칸만 비우고 고치던 이름 등은 둔다
        const id = String(saved.coatTypeId);
        setBreedDrafts((all) =>
          Object.fromEntries(Object.entries(all).map(([k, d]) => [k, d.coat === id ? { ...d, coat: "" } : d])),
        );
        setNewBreed((n) => (n.coat === id ? { ...n, coat: "" } : n)); // 새 품종 칸도 (이름은 둔다)
        // 비교 기준의 품종 기본값도 서버처럼 비운다: 비운 칸을 '직원이 고친 칸'로 보지 않게 (PR #256 리뷰)
        prevBreeds.current = (prevBreeds.current ?? []).map((x) =>
          x.defaultCoatTypeId === saved.coatTypeId ? { ...x, defaultCoatTypeId: null } : x,
        );
        setBreedBase(prevBreeds.current);
      }
      setToast(savedToast(saved));
      coatQuery.retry();
      breedQuery.retry(); // 숨긴 털 유형은 품종 기본값에서 빠진다
    }
  }

  const loadFailure = (!breeds && breedQuery.failure) || (!coats && coatQuery.failure);
  if (loadFailure) {
    return (
      <ErrorState
          message={loadFailure.message}
          onRetry={
            loadFailure.retry
              ? () => {
                  if (!breeds) breedQuery.retry();
                  if (!coats) coatQuery.retry();
                }
              : undefined
          }
          retrying={breedQuery.loading || coatQuery.loading}
        />
    );
  }

  const editRow = (set: typeof setBreedDrafts, id: number, patch: Partial<RowDraft>) =>
    set((all) => ({ ...all, [id]: { ...all[id], ...patch } }));

  return (
    <div className={`${styles.section} ${styles.panel}`}>
      {toast && <Toast message={toast} onClose={() => setToast(null)} />}
      <h2 className={styles.sectionTitle}>선택지</h2>

      <h3 className={styles.subTitle}>품종</h3>
      {breedSave.failure && <Notice tone="danger">{breedSave.failure.message}</Notice>}
      {breedAdd.failure && <Notice tone="danger">{breedAdd.failure.message}</Notice>}
      <form className={styles.addRow} onSubmit={(e) => void addBreed(e)}>
        <select className={styles.text} aria-label="새 품종 동물 종류" value={newBreed.species} disabled={breedSave.saving || breedAdd.saving}
          onChange={(e) => setNewBreed((n) => ({ ...n, species: e.target.value as Species }))}>
          {(Object.keys(SPECIES_LABEL) as Species[]).map((sp) => (
            <option key={sp} value={sp}>{SPECIES_LABEL[sp]}</option>
          ))}
        </select>
        <input className={styles.text} aria-label="새 품종 이름" placeholder="새 품종 이름" maxLength={50} value={newBreed.name}
          disabled={breedSave.saving || breedAdd.saving} onChange={(e) => setNewBreed((n) => ({ ...n, name: e.target.value }))} />
        <select className={styles.text} aria-label="새 품종 기본 털 유형" value={newBreed.coat} disabled={breedSave.saving || breedAdd.saving}
          onChange={(e) => setNewBreed((n) => ({ ...n, coat: e.target.value }))}>
          <option value="">기본 털 유형 없음</option>
          {coatBase.filter((c) => c.isActive).map((c) => (
            <option key={c.coatTypeId} value={c.coatTypeId}>{c.name}</option>
          ))}
        </select>
        <Button type="submit" size="sm" disabled={!newBreed.name.trim()} loading={breedAdd.saving}>품종 추가</Button>
      </form>
      <div className={styles.card} aria-busy={!breeds}>
        <table className={styles.table}>
          <thead>
            <tr>
              <th scope="col">동물 종류</th>
              <th scope="col">이름</th>
              <th scope="col">기본 털 유형</th>
              <th scope="col">순서</th>
              <th scope="col">사용</th>
              <th scope="col">
                <span className={styles.visuallyHidden}>저장</span>
              </th>
            </tr>
          </thead>
          <tbody>
            {breedBase.map((b) => {
              const d = breedDrafts[b.breedId];
              if (!d) return null;
              const changed = !same(d, breedDraft(b));
              return (
                <tr key={b.breedId}>
                  {/* 동물 종류는 만든 뒤 바꾸지 않는다 (#414) */}
                  <td>{SPECIES_LABEL[b.species]}</td>
                  <td>
                    <input className={styles.text} aria-label={`${b.name} 이름`} maxLength={50} value={d.name}
                      disabled={breedSave.saving} onChange={(e) => editRow(setBreedDrafts, b.breedId, { name: e.target.value })} />
                  </td>
                  <td>
                    <select className={styles.text} aria-label={`${b.name} 기본 털 유형`} value={d.coat}
                      disabled={breedSave.saving} onChange={(e) => editRow(setBreedDrafts, b.breedId, { coat: e.target.value })}>
                      <option value="">없음</option>
                      {coatBase.filter((c) => c.isActive || String(c.coatTypeId) === d.coat).map((c) => (
                        <option key={c.coatTypeId} value={c.coatTypeId}>{c.name}</option>
                      ))}
                    </select>
                  </td>
                  <td>
                    <input className={styles.number} type="number" min={0} aria-label={`${b.name} 순서`} value={d.sortOrder}
                      disabled={breedSave.saving} onChange={(e) => editRow(setBreedDrafts, b.breedId, { sortOrder: e.target.value })} />
                  </td>
                  <td>
                    <Checkbox label="사용" checked={d.isActive} disabled={breedSave.saving}
                      onChange={(v) => editRow(setBreedDrafts, b.breedId, { isActive: v })} />
                  </td>
                  <td>
                    <Button size="sm" variant="secondary" disabled={!changed || rowInvalid(d)} loading={breedSave.saving}
                      onClick={() => void saveBreed(b)}>저장</Button>
                  </td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>

      <h3 className={styles.subTitle}>털 유형</h3>
      {coatSave.failure && <Notice tone="danger">{coatSave.failure.message}</Notice>}
      <div className={styles.card} aria-busy={!coats}>
        <table className={styles.table}>
          <thead>
            <tr>
              <th scope="col">이름</th>
              <th scope="col">미용 기본 간격(주)</th>
              <th scope="col">순서</th>
              <th scope="col">사용</th>
              <th scope="col">
                <span className={styles.visuallyHidden}>저장</span>
              </th>
            </tr>
          </thead>
          <tbody>
            {coatBase.map((c) => {
              const d = coatDrafts[c.coatTypeId];
              if (!d) return null;
              const changed = !same(d, coatDraft(c));
              return (
                <tr key={c.coatTypeId}>
                  <td>
                    <input className={styles.text} aria-label={`${c.name} 이름`} maxLength={20} value={d.name}
                      disabled={coatSave.saving} onChange={(e) => editRow(setCoatDrafts, c.coatTypeId, { name: e.target.value })} />
                  </td>
                  <td>{c.defaultGroomWeeks}</td>
                  <td>
                    <input className={styles.number} type="number" min={0} aria-label={`${c.name} 순서`} value={d.sortOrder}
                      disabled={coatSave.saving} onChange={(e) => editRow(setCoatDrafts, c.coatTypeId, { sortOrder: e.target.value })} />
                  </td>
                  <td>
                    <Checkbox label="사용" checked={d.isActive} disabled={coatSave.saving}
                      onChange={(v) => editRow(setCoatDrafts, c.coatTypeId, { isActive: v })} />
                  </td>
                  <td>
                    <Button size="sm" variant="secondary" disabled={!changed || rowInvalid(d)} loading={coatSave.saving}
                      onClick={() => void saveCoat(c)}>저장</Button>
                  </td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>
    </div>
  );
}
