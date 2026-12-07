"use client";

import { useEffect, useRef, useState } from "react";
import { Badge } from "@/components/ui/Badge";
import { Button } from "@/components/ui/Button";
import { Checkbox } from "@/components/ui/Checkbox";
import { Notice } from "@/components/ui/Notice";
import { SegmentedControl } from "@/components/ui/SegmentedControl";
import { TextField } from "@/components/ui/TextField";
import { Toast } from "@/components/ui/Toast";
import { ApiError, LOAD_FAILED_MESSAGE, newIdempotencyKey, SAVE_FAILED_MESSAGE } from "@/lib/api/client";
import {
  getContactHistory,
  getContactPanel,
  saveContact,
  sendMockSms,
  type ContactHistoryItem,
  type ContactMethod,
  type ContactPanel as Panel,
  type ContactResult,
  type TalkedWith,
} from "@/lib/api/contact";
import { todayKst } from "@/lib/utils/date";
import { formatPhone } from "@/lib/utils/phone";
import { clipChars } from "@/lib/utils/text";
import type { PageData } from "@/types/common";
import {
  canSave,
  COPY,
  defaultNextContactDate,
  historyPager,
  lastContactLine,
  panelShortcut,
  householdResult,
  isContactDirty,
  isNightKst,
  isSecondDayNoAnswer,
  MEMO_MAX,
  isSecondDayItem,
  savedToast,
  secondDayCopy,
  todayContactMessage,
  type Results,
} from "./contactRules";
import { ResultButtons } from "./ResultButtons";
import { SmsPreviewDialog } from "./SmsPreviewDialog";
import {
  fetchGroomers,
  fetchReservationSettings,
  RESERVATION_API_READY,
  type Groomer,
  type ReservationSettings,
} from "@/lib/api/reservation";
import { ReservationFields } from "./reservation/ReservationFields";
import {
  bookedGroups,
  EMPTY_RESERVATION,
  hasIncompleteReservation,
  staleReservationKeys,
  toReservationDrafts,
  type ReservationInput,
} from "./reservation/reservationDrafts";
import { nowKstHhmm } from "./reservation/reservationSlots";
import styles from "./contact.module.css";

/** 지난 시각 예약: 서버 RESERVATION_OUT_OF_HOURS와 같은 문구 (정책 4-2 '예약 시간 밖', #507) */
const RESERVATION_TIME_PASSED =
  "예약할 수 없는 시간이라 저장하지 못했습니다. 영업시간 안에서, 지금보다 뒤이고 2개월 안인 시간을 30분 칸의 시작 시각(예: 10:00, 10:30)으로 골라 주세요.";

// CMP ContactPanel (S-04, FR-CNT-001 · 002 · 006, 화면 설계 SCR-S04). 목록은 그대로 두고 목록 오른쪽에 누른 줄 높이에서 연다. 좁은 화면은 줄 아래 (#535).
// 입력 칸은 결과와 상관없이 늘 보인다 (#153 결정). 후속 처리 결과 안내는 #154, [문자 보내기]는 #174, 같은 집 일괄 적용은 #179.
const TAG_LABEL: Record<string, string> = {
  NO_CONTACT: "연락 원치 않음",
  SMS_ONLY: "문자만",
  SENSITIVE: "예민함",
  CONTACT_TIME: "연락 선호 시간",
};
const METHOD_LABEL: Record<ContactMethod, string> = { PHONE: "전화", SMS: "문자" };

function itemLabel(serviceType: "VACCINE" | "GROOMING", vaccineTypeName: string | null): string {
  return serviceType === "VACCINE" ? (vaccineTypeName ?? "") : "미용";
}

export function ContactPanel({
  guardianId,
  onSaved,
  onClose,
  onDirtyChange,
  onBusyChange,
}: {
  guardianId: number;
  /** 저장 뒤 목록을 다시 부르게 알린다. 연락 결과 저장이면 정책 4-2 안내 문구를 넘긴다: 부르는 쪽이 패널을 닫고 안내를 띄운다 (#680) */
  onSaved: (savedMessage?: string) => void;
  onClose: () => void;
  /** 저장하지 않은 입력이 생기거나 없어질 때 알린다. 다른 보호자 줄 · [닫기]의 나가기 경고는 부르는 쪽이 한다 (#243) */
  onDirtyChange?: (dirty: boolean) => void;
  /** 결과 저장 · 문자 보내기가 진행 중인지 알린다. 그동안 부르는 쪽은 줄 다시 누르기로 패널을 닫지 않는다 (PR #536 리뷰) */
  onBusyChange?: (busy: boolean) => void;
}) {
  const today = todayKst();
  const [panel, setPanel] = useState<Panel | null>(null);
  const [history, setHistory] = useState<PageData<ContactHistoryItem> | null>(null);
  const [historyPage, setHistoryPage] = useState(1);
  const [historyError, setHistoryError] = useState(false);
  // 지난 연락 1쪽 첫 줄(최근 순). 쪽을 넘겨도 위 요약 한 줄은 그대로 (#441)
  const [latest, setLatest] = useState<ContactHistoryItem | undefined>(undefined);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [reload, setReload] = useState(0);

  const [results, setResults] = useState<Results>({});
  const [method, setMethod] = useState<ContactMethod>("PHONE");
  const [talkedWith, setTalkedWith] = useState<TalkedWith>("SELF");
  const [nextDate, setNextDate] = useState("");
  const [nextDateTouched, setNextDateTouched] = useState(false);
  const [memo, setMemo] = useState("");
  // 같은 집 일괄 적용은 기본 꺼 둔다 (POL-CNT-004)
  const [applyToHousehold, setApplyToHousehold] = useState(false);
  // '예약함'에서 함께 잡는 예약 (#434). RESERVATION_API_READY가 꺼져 있으면 부르지도, 그리지도, 보내지도 않는다
  const [reservationInputs, setReservationInputs] = useState<Record<string, ReservationInput>>({});
  const [reservationSettings, setReservationSettings] = useState<ReservationSettings | null>(null);
  const [groomers, setGroomers] = useState<Groomer[]>([]);
  const [saving, setSaving] = useState(false);
  const [saveError, setSaveError] = useState<string | null>(null);
  const [toast, setToast] = useState<string | null>(null);
  const pendingNotice = useRef<string | null>(null);
  // 저장 키는 저장이 성공할 때까지 그대로 쓴다 (K15). 응답을 못 받은 뒤 입력을 고쳐 다시 보내면 서버가 같은 키 · 다른 본문으로 보고
  // 409 IDEMPOTENCY_BODY_CHANGED를 준다: 처음 저장이 이미 됐으니 새로 불러와 보여 준다. 본문마다 새 키를 쓰면 연락이 두 번
  // 저장되고, 처음 응답을 그대로 받으면 고친 내용이 빠진 채 성공으로 보였다 (#475, PR #459 · #465 CodeRabbit 리뷰)
  const saveKey = useRef<string | null>(null);
  const dialog = useRef<HTMLDialogElement>(null);
  // [문자 보내기]는 결과 저장과 따로인 요청이라 키도 따로 (K15)
  const [smsKey, setSmsKey] = useState(newIdempotencyKey);
  const [smsSending, setSmsSending] = useState(false);
  const [smsError, setSmsError] = useState<string | null>(null);
  const nightDialog = useRef<HTMLDialogElement>(null);
  const [smsPreviewOpen, setSmsPreviewOpen] = useState(false);

  // 보호자가 바뀌면 부르는 쪽이 key={guardianId}로 새로 만든다 (targets/page.tsx). 그래서 입력을 따로 비우지 않는다.
  useEffect(() => {
    let stale = false;
    setLoadError(null);
    getContactPanel(guardianId)
      .then((p) => {
        if (stale) return;
        setPanel(p);
        // 새로 불러오기에 성공한 뒤에 '화면을 새로 불러왔습니다' 안내를 보인다 (PR #508 CodeRabbit 리뷰)
        if (pendingNotice.current) setToast(pendingNotice.current);
        pendingNotice.current = null;
      })
      .catch((e: unknown) => {
        if (stale) return;
        pendingNotice.current = null;
        setPanel(null);
        setLoadError(e instanceof ApiError && e.status === 403 ? e.message : LOAD_FAILED_MESSAGE);
      });
    return () => {
      stale = true;
    };
  }, [guardianId, reload]);

  useEffect(() => {
    let stale = false;
    setHistoryError(false);
    getContactHistory(guardianId, historyPage)
      .then((h) => {
        if (stale) return;
        setHistory(h);
        if (historyPage === 1) setLatest(h.items[0]);
      })
      .catch(() => {
        if (stale) return;
        setHistory(null);
        setHistoryError(true);
      });
    // 2쪽 이상을 보는 중에도 저장 · 문자 뒤 요약은 최신 1쪽 첫 줄이어야 한다 (#441)
    if (historyPage > 1) {
      getContactHistory(guardianId, 1)
        .then((h) => !stale && setLatest(h.items[0]))
        .catch(() => !stale && setHistoryError(true)); // 요약 갱신 실패도 숨기지 않고 이력 오류 · 다시 시도로 알린다
    }
    return () => {
      stale = true;
    };
  }, [guardianId, historyPage, reload]);
  const pager = historyPager(historyPage, history);

  const items = panel?.pets.flatMap((p) => p.items) ?? [];

  useEffect(() => {
    if (!RESERVATION_API_READY) return;
    let stale = false;
    // 못 불러오면 예약 칸을 보이지 않고 지금처럼 '예약함'만 저장한다 (POL-RSV-011)
    Promise.all([fetchReservationSettings(), fetchGroomers()])
      .then(([s, g]) => {
        if (stale) return;
        setReservationSettings(s);
        setGroomers(g);
      })
      .catch(() => undefined);
    return () => {
      stale = true;
    };
  }, []);
  const booked = RESERVATION_API_READY && reservationSettings && panel ? bookedGroups(panel.pets, results) : [];
  const reservationIncomplete = hasIncompleteReservation(booked, reservationInputs);

  // 문자 키는 보낼 항목 목록에 묶는다: 목록이 바뀌면 새 키, 같은 목록을 다시 보내면 같은 키 (K15, PR #245 리뷰).
  // 응답을 못 받은 뒤 목록이 바뀌었는데 같은 키로 보내면 서버가 처음 응답만 돌려줘 새 항목이 기록되지 않는다
  const smsItemIds = items.map((i) => i.scheduleId).join(",");
  useEffect(() => {
    setSmsKey(newIdempotencyKey());
  }, [smsItemIds]);

  const dirty = isContactDirty(results, memo, nextDateTouched);
  useEffect(() => {
    onDirtyChange?.(dirty);
  }, [dirty, onDirtyChange]);
  const busy = saving || smsSending;
  useEffect(() => {
    onBusyChange?.(busy);
  }, [busy, onBusyChange]);

  function choose(next: Results) {
    setResults(next);
    if (!nextDateTouched) setNextDate(defaultNextContactDate(next, today));
    // 결과가 섞이면 다른 아이에게 남길 '같은 결과'가 없어 일괄 적용을 끈다 (#179)
    if (householdResult(items, next) === null) setApplyToHousehold(false);
  }

  function chooseAll(result: ContactResult) {
    choose(Object.fromEntries(items.map((i) => [i.scheduleId, result])));
  }

  // 2일차 확인 창은 저장을 누른 때의 최신 주기 상태와 한국 날짜로 판단한다 (PR #225 리뷰):
  // 패널을 연 사이 다른 직원이 남긴 '전화 안 받음'이나 자정을 넘긴 경우에도 확인 없이 주기가 끝나지 않게
  async function requestSave() {
    if (!panel) return;
    setSaving(true);
    let latest = items;
    try {
      const fresh = (await getContactPanel(guardianId)).pets.flatMap((p) => p.items);
      latest = items.map((i) => fresh.find((f) => f.scheduleId === i.scheduleId) ?? i);
    } catch {
      // 못 불러오면 지금 화면 값으로 판단한다. 저장 자체는 서버가 최신 상태로 처리한다
    }
    if (isSecondDayNoAnswer(latest, results, todayKst())) {
      setSaving(false);
      dialog.current?.showModal();
      return;
    }
    void save();
  }

  // 밤 9시~아침 8시면 경고 창을 먼저 띄우고, 보낼 수는 있다 (POL-CNT-007). 누른 순간의 한국 시간으로 판단한다.
  // 그다음 문구 미리보기 → [모의 발송으로 기록] (FR-CNT-007, SCR-S04-07, #180)
  function requestSms() {
    if (isNightKst()) nightDialog.current?.showModal();
    else setSmsPreviewOpen(true);
  }

  // 패널의 예정 항목 전부로 문자 한 통. 문구 종류는 서버가 정한다 (#174 결정)
  async function sendSms() {
    setSmsPreviewOpen(false);
    setSmsSending(true);
    setSmsError(null);
    try {
      const res = await sendMockSms({ guardianId, items: items.map((i) => ({ scheduleId: i.scheduleId })) }, smsKey);
      // 못 보냈어도 기록은 남았다. 다시 누르면 새 기록이라 새 키 (K21)
      setToast(res.sent ? COPY.smsSent : COPY.smsFailed);
      setSmsKey(newIdempotencyKey());
      setReload((n) => n + 1);
      onSaved();
    } catch (e) {
      setSmsError(e instanceof ApiError && e.status >= 400 && e.status < 500 ? e.message : SAVE_FAILED_MESSAGE);
    } finally {
      setSmsSending(false);
    }
  }

  async function save() {
    if (!panel) return;
    dialog.current?.close();
    const stale = staleReservationKeys(booked, reservationInputs, todayKst(), nowKstHhmm());
    if (stale.length > 0) {
      const cleared = { ...reservationInputs };
      for (const k of stale) cleared[k] = { ...cleared[k], startTime: "" };
      setReservationInputs(cleared);
      setSaveError(RESERVATION_TIME_PASSED);
      setSaving(false); // requestSave가 켠 저장 중을 풀어야 다시 고를 수 있다 (PR #459 CodeRabbit 리뷰)
      return;
    }
    setSaving(true);
    setSaveError(null);
    try {
      const input = {
          guardianId,
          method,
          talkedWith: method === "PHONE" ? talkedWith : null,
          memo: memo.trim() || null,
          nextContactDate: nextDate || null,
          items: items.map((i) => ({ scheduleId: i.scheduleId, result: results[i.scheduleId] as ContactResult })),
          applyToHousehold,
          // 스위치가 꺼져 있으면 칸 자체가 없어 본문이 지금과 같다 (#434)
          ...(booked.length > 0 ? { reservations: toReservationDrafts(booked, reservationInputs) } : {}),
      };
      saveKey.current ??= newIdempotencyKey();
      const saved = await saveContact(input, saveKey.current);
      // 안내는 부르는 쪽이 패널을 닫으며 띄운다 (#680)
      clearAfterSave(savedToast(saved.followUp));
    } catch (e) {
      if (e instanceof ApiError && e.code === "IDEMPOTENCY_BODY_CHANGED") {
        // 처음 저장이 이미 끝났다: 입력을 비우고 새로 불러오면 '오늘 이미 연락함'과 지난 연락에 저장된 내용이 보인다
        clearAfterSave();
        pendingNotice.current = e.message; // 정책 4-2 '같은 저장을 고쳐 다시 보냄' (#507), 새로 불러온 뒤에 알린다
        return;
      }
      // 자동으로 다시 보내지 않고 입력을 둔다 (POL-ERR-002). 4xx는 서버 문구(입력 확인 · 무지개다리 등)
      setSaveError(e instanceof ApiError && e.status >= 400 && e.status < 500 ? e.message : SAVE_FAILED_MESSAGE);
    } finally {
      setSaving(false);
    }
  }

  function clearAfterSave(savedMessage?: string) {
    saveKey.current = null;
    setResults({});
    setReservationInputs({});
    setApplyToHousehold(false);
    setNextDate("");
    setNextDateTouched(false);
    setMemo("");
    setReload((n) => n + 1);
    onSaved(savedMessage);
  }

  const g = panel?.guardian;
  const lastLine = g ? lastContactLine(latest, g.preferredContact) : null;
  const secondDay = g ? secondDayCopy(g.smsAgreed) : null;
  const hasSecondDay = items.some((i) => isSecondDayItem(i, today));

  return (
    <aside className={styles.panel} aria-label="연락 패널">
      {/* 위 칸: 보호자 · 번호 · 태그 · 오늘 안내. 그 아래 입력 칸 · 지난 연락과 선으로 나눈다 (디자인 캔버스, #394) */}
      <div className={styles.top}>
        <div className={styles.head}>
          <h2>{g ? g.name : "연락 패널"}</h2>
          <Button variant="ghost" size="sm" onClick={onClose}>
            닫기
          </Button>
        </div>

        {loadError && <Notice tone="danger">{loadError}</Notice>}

        {g && (
          <>
            <dl className={styles.info}>
              <dt>번호</dt>
              <dd>
                {formatPhone(g.phone)} {g.phoneStatus === "WRONG" && <Badge tone="danger">번호 오류</Badge>}
              </dd>
              {g.subPhone && (
                <>
                  <dt>보조 연락처</dt>
                  <dd>{formatPhone(g.subPhone)}</dd>
                </>
              )}
              {g.preferredContact && (
                <>
                  <dt>선호 연락</dt>
                  <dd>{METHOD_LABEL[g.preferredContact]}</dd>
                </>
              )}
            </dl>
            {g.tags.length > 0 && (
              <p className={styles.tags}>
                {g.tags.map((t) => (
                  <Badge key={t} tone="warning">
                    {t === "CONTACT_TIME" && g.contactTimeNote
                      ? `${TAG_LABEL[t]}: ${g.contactTimeNote}`
                      : TAG_LABEL[t] ?? t}
                  </Badge>
                ))}
              </p>
            )}

            {lastLine && <p className={styles.hint}>{lastLine}</p>}
            {panel.todayContact && (
              <Notice tone="info">{todayContactMessage(panel.todayContact.staffName, panel.todayContact.time)}</Notice>
            )}
            {hasSecondDay && secondDay && <Notice tone="warning">{secondDay.notice}</Notice>}
          </>
        )}
      </div>

      {g && (
        <>
          {items.length > 0 && (
            <form
              className={styles.form}
              onSubmit={(e) => {
                e.preventDefault();
                void requestSave();
              }}
              onKeyDown={(e) => {
                if (saving) return;
                const el = e.target as HTMLElement;
                const action = panelShortcut(
                  e.key,
                  { tag: el.tagName, resultButton: el.hasAttribute("aria-pressed") },
                  e.ctrlKey || e.altKey || e.metaKey,
                );
                if (!action) return;
                e.preventDefault();
                if (action === "save") {
                  // [저장]이 꺼져 있으면(결과 · 예약 칸 빔 등) 누르지 않는다. 버튼 조건을 그대로 따른다
                  const submit = e.currentTarget.querySelector<HTMLButtonElement>('button[type="submit"]');
                  if (submit && !submit.disabled) submit.click();
                } else chooseAll(action.result);
              }}
            >
              <ResultButtons label="모든 항목에 같은 결과" value={undefined} onChange={chooseAll} disabled={saving} />
              <p className={styles.hint}>{COPY.shortcutHint}</p>
              <ul className={styles.items}>
                {panel.pets.map((pet) =>
                  pet.items.map((i) => (
                    <li key={i.scheduleId} className={styles.item}>
                      <span className={styles.itemName}>
                        {pet.name} · {itemLabel(i.serviceType, i.vaccineTypeName)} · {i.dueDate}{" "}
                        {i.missed && <Badge tone="danger">누락</Badge>}
                      </span>
                      <ResultButtons
                        label={`${pet.name} ${itemLabel(i.serviceType, i.vaccineTypeName)} 결과`}
                        value={results[i.scheduleId]}
                        onChange={(r) => choose({ ...results, [i.scheduleId]: r })}
                        disabled={saving}
                      />
                    </li>
                  )),
                )}
              </ul>

              {reservationSettings &&
                booked.map((group) => (
                  <ReservationFields
                    key={group.key}
                    group={group}
                    settings={reservationSettings}
                    groomers={groomers}
                    today={today}
                    nowHhmm={nowKstHhmm()}
                    value={reservationInputs[group.key] ?? EMPTY_RESERVATION}
                    onChange={(next) => setReservationInputs({ ...reservationInputs, [group.key]: next })}
                    disabled={saving}
                  />
                ))}
              {reservationSettings && booked.length > 0 && <p className={styles.hint}>{COPY.reservationNote}</p>}

              <SegmentedControl<ContactMethod>
                label="연락 방법"
                options={[
                  { value: "PHONE", label: "전화" },
                  { value: "SMS", label: "문자", disabled: !g.smsAgreed },
                ]}
                value={method}
                onChange={setMethod}
              />
              {!g.smsAgreed && <p className={styles.hint}>{COPY.smsNotAgreed}</p>}
              {method === "PHONE" && (
                <SegmentedControl<TalkedWith>
                  label="통화한 사람"
                  options={[
                    { value: "SELF", label: "본인" },
                    { value: "FAMILY", label: "가족" },
                  ]}
                  value={talkedWith}
                  onChange={setTalkedWith}
                />
              )}
              <TextField
                label="다음 연락 예정일"
                type="date"
                value={nextDate}
                min={today}
                onChange={(v) => {
                  setNextDate(v);
                  setNextDateTouched(true);
                }}
              />
              <label className={styles.memo}>
                <span>메모</span>
                <textarea value={memo} rows={3} onChange={(e) => setMemo(clipChars(memo, e.target.value, MEMO_MAX))} />
                <span className={styles.hint}>{COPY.memoGuide}</span>
              </label>

              {/* 같은 집 일괄 적용 (FR-CNT-006, POL-CNT-004 기본 꺼짐). 이름은 화면 설계 SCR-S04-02 (정책 4장에는 문구 없음).
                  모든 항목이 같은 결과일 때만 켤 수 있다. 내용이 바뀌므로 켜고 끌 때 새 키 (K15) */}
              <Checkbox
                label="같은 집 다른 아이에게도 같은 결과 적용"
                checked={applyToHousehold}
                disabled={saving || householdResult(items, results) === null} // 저장 중에는 고정 (PR #310 리뷰)
                onChange={setApplyToHousehold}
              />

              {saveError && <Notice tone="danger">{saveError}</Notice>}
              {/* 결과 저장과 문자 보내기는 한쪽이 진행 중이면 다른 쪽을 끈다 (PR #245 리뷰) */}
              <Button type="submit" size="lg" loading={saving} disabled={smsSending || !canSave(items, results, memo) || reservationIncomplete}>
                연락 결과 저장
              </Button>

              {/* 수신 동의가 없으면 꺼지고 안내는 위 연락 방법 아래에 있다 (SCR-S04-03). 서버도 409로 막는다 */}
              <div className={styles.smsRow}>
                <Button variant="secondary" loading={smsSending} disabled={saving || !g.smsAgreed} onClick={requestSms}>
                  문자 보내기
                </Button>
                <p className={styles.hint}>{COPY.smsNote}</p>
              </div>
              {smsError && <Notice tone="danger">{smsError}</Notice>}
            </form>
          )}

          <dialog ref={nightDialog} className={styles.dialog} aria-labelledby="night-sms-title">
            <p id="night-sms-title">{COPY.nightWarning}</p>
            <div className={styles.dialogActions}>
              <Button variant="secondary" onClick={() => nightDialog.current?.close()}>
                취소
              </Button>
              <Button
                onClick={() => {
                  nightDialog.current?.close();
                  setSmsPreviewOpen(true);
                }}
              >
                문자 보내기
              </Button>
            </div>
          </dialog>

          <SmsPreviewDialog
            open={smsPreviewOpen}
            guardianId={guardianId}
            scheduleIds={items.map((i) => i.scheduleId)}
            onCancel={() => setSmsPreviewOpen(false)}
            onConfirm={() => void sendSms()}
          />

          <dialog ref={dialog} className={styles.dialog} aria-labelledby="second-day-title">
            {secondDay && (
              <>
                <p id="second-day-title">{secondDay.notice}</p>
                {secondDay.detail && <p className={styles.hint}>{secondDay.detail}</p>}
                <div className={styles.dialogActions}>
                  <Button variant="secondary" onClick={() => dialog.current?.close()}>
                    취소
                  </Button>
                  <Button onClick={() => void save()}>{secondDay.confirm}</Button>
                </div>
              </>
            )}
          </dialog>

          <section className={styles.history} aria-label="지난 연락">
            <h3>지난 연락</h3>
            {historyError && (
              <Notice
                tone="danger"
                actions={
                  <Button variant="ghost" size="sm" onClick={() => setReload((n) => n + 1)}>
                    다시 시도
                  </Button>
                }
              >
                {LOAD_FAILED_MESSAGE}
              </Notice>
            )}
            {history && history.total === 0 && <p className={styles.hint}>{COPY.emptyHistory}</p>}
            {history && history.items.length > 0 && (
              <ul>
                {history.items.map((h) => (
                  <li key={h.id} className={styles.historyRow}>
                    <span>
                      {h.date} · {h.petName} · {h.summary}
                    </span>
                    {h.memo && <span className={styles.hint}>{h.memo}</span>}
                    <span className={styles.hint}>
                      {h.staffName} · {h.recordedAt.slice(11, 16)}
                    </span>
                  </li>
                ))}
              </ul>
            )}
            {(pager.prev || pager.next) && (
              <nav className={styles.pager} aria-label="지난 연락 페이지">
                {pager.prev && (
                  <Button variant="ghost" size="sm" onClick={() => setHistoryPage(historyPage - 1)}>
                    이전
                  </Button>
                )}
                {pager.next && (
                  <Button variant="ghost" size="sm" onClick={() => setHistoryPage(historyPage + 1)}>
                    다음
                  </Button>
                )}
              </nav>
            )}
          </section>
        </>
      )}

      {toast && <Toast message={toast} onClose={() => setToast(null)} />}
    </aside>
  );
}
