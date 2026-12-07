"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import Link from "next/link";
import { Badge } from "@/components/ui/Badge";
import { Button } from "@/components/ui/Button";
import { CautionTag } from "@/components/ui/CautionTag";
import { ErrorState } from "@/components/ui/ErrorState";
import { Notice } from "@/components/ui/Notice";
import { Toast } from "@/components/ui/Toast";
import { loadFailure, type Failure } from "@/lib/api/failure";
import { confirmPhone } from "@/lib/api/customer";
import { fetchPetDetail, type PetDetailResponse } from "@/lib/api/pet";
import { useSave } from "@/lib/hooks/useSave";
import { todayKst } from "@/lib/utils/date";
import { PetProfileForm, toProfileValues } from "@/features/customer/guardian/PetProfileForm";
import { TAG_LABELS, holdLabel, insuranceLabel } from "@/features/customer/guardian/guardianRules";
import { RainbowDialog } from "@/features/customer/rainbow/RainbowDialog";
import { isHeld } from "@/features/customer/rainbow/rainbowRules";
import { ageLabel } from "@/features/search/age";
import type { Role } from "@/types/common";
import { PET_COPY, SEVERE_TAG, cardPhotoUrl, dueBar, progressLabel, phoneBannerMessage, scheduleBadge, showsPhoneBanner, siblingTabLabel, speciesPrefix, householdTabs } from "./petRules";
import { Timeline } from "./Timeline";
import { VisitRecordModal } from "@/features/visit/VisitRecordModal";
import type { VisitServiceType } from "@/lib/api/visit";
import styles from "./pet.module.css";

// S-07 아이 상세 (FR-VIS-003 · FR-CUS-003 · FR-CUS-005). 미용사는 프로필 · 다음 예정일 · 미용 줄만 읽고 [미용 기록]만 본다 (POL-ACC-011).
// 숨김은 편의일 뿐이고 서버가 막는다 (NFR-SEC-002). [접종 기록] · [미용 기록]은 S-09 모달(#148)을 연다.
// 무지개다리 아이는 기록 버튼을 숨긴다 (#148). 회색 처리 등 나머지 정리는 초안 21이 맡는다.
export function PetDetail({ petId, role }: { petId: number; role: Role }) {
  const [detail, setDetail] = useState<PetDetailResponse | null>(null);
  const [loadError, setLoadError] = useState<Failure | null>(null);
  const [editing, setEditing] = useState(false);
  const [toast, setToast] = useState<string | null>(null);
  const [rainbowOpen, setRainbowOpen] = useState(false);
  const [visitModal, setVisitModal] = useState<VisitServiceType | null>(null);
  const [timelineKey, setTimelineKey] = useState(0);
  const [failedPhotoUrl, setFailedPhotoUrl] = useState<string | null>(null);
  const groomer = role === "GROOMER";

  const requestSeq = useRef(0);

  const load = useCallback(() => {
    setLoadError(null);
    const seq = ++requestSeq.current; // 늦게 도착한 옛 응답이 최신 상세를 덮어쓰지 않게 가장 나중에 보낸 요청만 반영한다
    fetchPetDetail(petId)
      .then((r) => {
        if (seq === requestSeq.current) setDetail(r);
      })
      .catch((e: unknown) => {
        if (seq === requestSeq.current) setLoadError(loadFailure(e));
      });
  }, [petId]);

  useEffect(() => {
    setDetail(null);
    setEditing(false);
    setRainbowOpen(false);
    load();
  }, [load]);

  const closeToast = useCallback(() => setToast(null), []);

  // 다시 읽기만 실패하면 보던 상세는 두고 위에 오류와 [다시 시도]를 띄운다 (POL-ERR-001, #636)
  const loadNotice = loadError && <ErrorState message={loadError.message} onRetry={loadError.retry ? load : undefined} />;
  if (!detail && loadNotice) return loadNotice;
  // 아이 상세의 로딩 문구는 정책에 없다: 글자 없이 스켈레톤과 aria-busy만 둔다 (문구를 지어내지 않는다)
  if (!detail) return <div className={styles.skeleton} aria-busy="true" />;
  const { pet, guardian, siblings, schedules, vaccineProgress } = detail;
  const rainbow = pet.status === "RAINBOW";
  const today = todayKst();
  // 무지개다리 아이는 이미 연락 대상에서 빠져 보류가 남아도 숨긴다 (#252, SCR-S07-02)
  const heldUntil = !rainbow && isHeld(pet.contactHoldUntil, today) ? pet.contactHoldUntil : null;
  const photoUrl = cardPhotoUrl(pet.photoUrl, groomer, failedPhotoUrl);

  return (
    <div className={styles.page}>
      {loadNotice}
      {siblings.length > 0 && (
        <nav className={styles.tabs} aria-label="같은 집 아이">
          {/* 같은 집 아이는 늘 등록 순(pet_id)으로 두고 지금 아이만 표시한다: 누를 때마다 순서가 바뀌지 않게 (QA) */}
          {householdTabs(pet, siblings).map((s) =>
            s.petId === pet.petId ? (
              <span key={s.petId} className={`${styles.tab} ${styles.tabCurrent}`} aria-current="page">
                {siblingTabLabel(s.name, s.status)}
              </span>
            ) : (
              <Link key={s.petId} href={`/pets/${s.petId}`} className={styles.tab}>
                {siblingTabLabel(s.name, s.status)}
              </Link>
            ),
          )}
        </nav>
      )}

      {/* 번호 확인 배너 (SCR-S07-02 · 03, FR-CUS-006). 미용사에게는 없다 (8-1 7번, 서버도 403) */}
      {showsPhoneBanner(role) && <PhoneCheckBanner guardian={guardian} onConfirmed={load} />}

      <section className={`${styles.card} ${rainbow ? styles.rainbow : ""}`} aria-label="프로필">
        {editing ? (
          <PetProfileForm
            pet={toProfileValues(pet)}
            onSaved={(message) => { setEditing(false); setToast(message); load(); }}
            onCancel={() => { setEditing(false); load(); }} // 프로필만 저장되고 사진이 실패한 뒤 [취소]해도 카드가 서버 값과 같게 (#322)
          />
        ) : (
          <div className={styles.profile}>
            {photoUrl && (
              // 수정 폼과 같이 로그인 쿠키로 받는 주소라 next/image 최적화를 거치지 않는다 (FR-CUS-004, #377)
              // eslint-disable-next-line @next/next/no-img-element
              <img src={photoUrl} alt={`${pet.name} 사진`} className={styles.photo}
                onError={() => setFailedPhotoUrl(photoUrl)} />
            )}
            <div className={styles.profileInfo}>
              <div className={styles.head}>
                <h1 className={styles.title}>{pet.name}</h1>
                <Badge tone={rainbow ? "neutral" : "success"}>{rainbow ? PET_COPY.rainbow : PET_COPY.active}</Badge>
                {pet.birthDateEstimated && <Badge>{PET_COPY.birthEstimated}</Badge>}
                {heldUntil && <Badge tone="warning">연락 보류</Badge>}
                {heldUntil && <span className={styles.meta}>{holdLabel(heldUntil)}</span>}
                {!groomer && <Button variant="secondary" size="sm" onClick={() => setEditing(true)}>수정</Button>}
              </div>
              <p className={styles.meta}>
                {pet.birthDate} ({ageLabel(pet.birthDate)}) · {speciesPrefix(pet.species, pet.speciesOther) && `${speciesPrefix(pet.species, pet.speciesOther)} · `}{pet.breed.name} · {pet.coatType.name}
              </p>
              {/* 선택 항목 (FR-CUS-004, SCR-S07-02 프로필 카드: 체중 · 등록번호 · 펫보험). 빈 칸은 '-' */}
              <p className={styles.meta}>
                체중 {pet.weightKg === null ? "-" : `${pet.weightKg}kg`} · 등록번호 {pet.registrationNo ?? "-"} · 펫보험{" "}
                {insuranceLabel(pet.hasPetInsurance)}
              </p>
              <div className={styles.row}>
                {groomer ? guardian.name : <Link href={`/guardians/${guardian.guardianId}`}>{guardian.name}</Link>}
                <span>번호 뒤 4자리 {guardian.phoneLast4}</span>
                {guardian.tags.map((t) => (
                  <CautionTag key={t} label={TAG_LABELS[t]} severe={t === SEVERE_TAG} />
                ))}
              </div>
            </div>
          </div>
        )}
      </section>

      {/* 무지개다리 아이는 기록 버튼이 없다 (SCR-S09-03, POL-END-002). 서버도 409로 막는다. [무지개다리로 표시]는 미용사에게 숨긴다 (POL-ACC-011) */}
      {/* [일정 요약 리포트]는 S-10 새 탭 (SCR-S07-07, #177). 미용사에게 숨기고 서버도 403 (POL-ACC-011). 무지개다리 아이도 숨기고 서버도 409 (POL-END-002, #277) */}
      {!rainbow && (
        <div className={styles.actions}>
          {!groomer && <Button onClick={() => setVisitModal("VACCINE")}>접종 기록</Button>}
          <Button onClick={() => setVisitModal("GROOMING")}>미용 기록</Button>
          {!groomer && (
            <Button variant="secondary" onClick={() => window.open(`/report/${pet.petId}`, "_blank", "noopener")}>
              일정 요약 리포트
            </Button>
          )}
          {!groomer && <Button variant="danger" onClick={() => setRainbowOpen(true)}>무지개다리로 표시</Button>}
        </div>
      )}
      {visitModal && (
        <VisitRecordModal
          petId={pet.petId}
          petName={pet.name}
          guardianId={guardian.guardianId}
          initialService={visitModal}
          groomer={groomer}
          onClose={() => setVisitModal(null)}
          onSaved={(message) => {
            setVisitModal(null);
            setToast(message);
            load(); // 다음 예정일 다시 읽기
            setTimelineKey((n) => n + 1); // 타임라인을 새로 만들어 첫 쪽 맨 위에 새 기록 (SCR-S09-07)
          }}
        />
      )}
      {rainbowOpen && (
        <RainbowDialog petId={pet.petId} petName={pet.name} onClose={() => setRainbowOpen(false)}
          onDone={() => {
            setRainbowOpen(false);
            // 표시는 서버에서 끝났다: 다시 읽기가 실패해도 기록 버튼이 남지 않게 먼저 바꿔 둔다 (POL-END-002)
            setDetail((d) => (d && { ...d, pet: { ...d.pet, status: "RAINBOW" } }));
            load();
          }} />
      )}

      <section className={styles.schedules} aria-label="다음 예정일">
        <div className={styles.sectionHead}>
          <h2 className={styles.sectionTitle}>다음 예정일</h2>
          {pet.groomInterval && <p className={styles.sectionNote}>개인 미용 주기 {pet.groomInterval.days}일</p>}
        </div>
        {schedules.length === 0 && <p className={styles.meta}>-</p>}
        {schedules.length > 0 && (
          <div className={styles.nextGrid}>
            {schedules.map((s) => {
              const badge = scheduleBadge(s.missed, s.dueDate, today);
              const tone = badge === "missed" ? styles.nextMissed : badge === "late" ? styles.nextLate : "";
              // 접종 진행 · 남은 날 막대 (FR-CUS-009, #443)
              const progress = s.vaccineType
                ? progressLabel(vaccineProgress?.find((p) => p.vaccineTypeId === s.vaccineType?.vaccineTypeId))
                : null;
              const bar = dueBar(s.dueDate, today);
              return (
                <div key={s.scheduleId} className={`${styles.next} ${tone}`}>
                  <span className={styles.nextName}>
                    {s.serviceType === "VACCINE" ? (s.vaccineType?.name ?? "접종") : "미용"}
                  </span>
                  <div className={styles.nextDate}>
                    <span className={`${styles.dueDate} ${badge === "missed" ? styles.missedDate : ""}`}>{s.dueDate}</span>
                    {badge === "missed" && <Badge tone="danger">{PET_COPY.missed}</Badge>}
                    {badge === "late" && <Badge tone="warning">{PET_COPY.late}</Badge>}
                  </div>
                  {progress && <span className={styles.progressLine}>{progress}</span>}
                  <div className={styles.dueBar}>
                    <span className={styles.dueTrack} aria-hidden="true">
                      <span
                        className={bar.over ? `${styles.dueFill} ${styles.dueOver}` : styles.dueFill}
                        style={{ width: `${Math.round(bar.fill * 100)}%` }}
                      />
                    </span>
                    <span className={bar.over ? styles.dueOverText : styles.meta}>{bar.label}</span>
                  </div>
                </div>
              );
            })}
          </div>
        )}
      </section>

      <Timeline key={timelineKey} petId={pet.petId} showFilter={!groomer} groomer={groomer} onEdited={setToast} />
      {toast && <Toast message={toast} onClose={closeToast} />}
    </div>
  );
}

// 번호 확인 배너 (FR-CUS-006, #170). [확인함] → 확인 날짜 오늘 · 번호 오류 풀림 → 다시 불러오면 배너가 사라진다.
// [번호 수정] → S-06 보호자 상세 (SCR-S07-07). 저장 실패 · 다시 시도는 공통 (useSave, POL-ERR-002)
function PhoneCheckBanner({
  guardian,
  onConfirmed,
}: {
  guardian: PetDetailResponse["guardian"];
  onConfirmed: () => void;
}) {
  const { save, saving, failure } = useSave();
  const message = phoneBannerMessage(guardian);
  if (!message) return null;
  const confirm = () =>
    save((key) => confirmPhone(guardian.guardianId, { idempotencyKey: key }), guardian.guardianId).then(
      (r) => r && onConfirmed(),
    );
  return (
    <>
      <Notice
        tone={guardian.phoneStatus === "WRONG" ? "danger" : "warning"}
        actions={
          <>
            <Button size="sm" loading={saving} onClick={() => void confirm()}>
              확인함
            </Button>
            <Link href={`/guardians/${guardian.guardianId}`}>번호 수정</Link>
          </>
        }
      >
        {message}
      </Notice>
      {failure && (
        <Notice
          tone="danger"
          actions={failure.retry ? <Button size="sm" variant="ghost" onClick={() => void confirm()}>다시 시도</Button> : undefined}
        >
          {failure.message}
        </Notice>
      )}
    </>
  );
}
