"use client";

import { Suspense, useRef, useState } from "react";
import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { ErrorState } from "@/components/ui/ErrorState";
import { PageGuide } from "@/components/ui/PageGuide";
import { getTargetSummary, getTargets, type TargetLine, type TargetSummary, type TargetTab } from "@/lib/api/target";
import { fetchSettings, getGuardians, type GuardianListLine } from "@/lib/api/customer";
import type { PageData } from "@/types/common";
import { useLeaveConfirm } from "@/lib/hooks/useLeaveConfirm";
import { useQueryWithRetry } from "@/lib/hooks/useQueryWithRetry";
import { todayKst } from "@/lib/utils/date";
import { TargetRow } from "@/features/target/TargetRow";
import { GuardianRow } from "@/features/target/GuardianRow";
import { missedGuide, pagerSummary, prevPage } from "@/features/target/lineInfo";
import styles from "@/features/target/target.module.css";
import { ContactPanel } from "@/features/contact/ContactPanel";
import contactStyles from "@/features/contact/contact.module.css";

// S-03 고객관리 (예전 '연락 대상', #463). 연락 대상 탭(오늘 · 이번 주 · 누락)에 모든 보호자를 보는 '전체' 탭을 더했다.
// '전체'는 보호자 단위 이름순 10명씩이고 줄을 누르면 보호자 상세로 간다. 목록은 한 쪽에 10개 (서버가 정함).
// 아래는 연락 대상 탭 설명 (FR-TGT-001 ~ 003). 문구는 정책 4-2 · 4-4, 배치는 화면 설계 SCR-S03.
// 오늘 · 이번 주는 서버가 한국 시간으로 판단한다 (POL-TGT-001). ?tab= 으로 탭을 연다 (대시보드 카드 #156).
// 줄을 누르면 목록을 그대로 두고 오른쪽에 연락 패널(S-04, #153)이 열린다. 저장하면 목록 · 탭 숫자를 다시 부른다.
// 패널에 저장하지 않은 입력이 있으면 다른 보호자 줄 · [닫기] · 링크에 나가기 경고 (FR-COM-003, #243).
// 줄 클릭은 링크가 아니라 훅이 자동으로 못 잡으므로 confirmLeave로 감싼다.
type Tab = TargetTab | "all";
type Loaded =
  | { shown: string; kind: "all"; result: PageData<GuardianListLine> }
  | { shown: string; kind: "targets"; result: PageData<TargetLine> };

const EMPTY: Record<Tab, string> = {
  today: "오늘 연락할 아이가 없습니다. 이번 주 탭에서 미리 연락할 수 있습니다.",
  week: "이번 주 연락할 아이가 없습니다.",
  missed: "누락된 아이가 없습니다.",
  all: "아직 기록이 없습니다.", // 정책 4장에 없는 빈 상태라 POL-ERR-008 공통 문구
};
const TABS: { value: Tab; label: string }[] = [
  { value: "today", label: "오늘" },
  { value: "week", label: "이번 주(월~일)" },
  { value: "missed", label: "누락" },
  { value: "all", label: "전체" },
];

function parseTab(raw: string | null): Tab {
  return raw === "week" || raw === "missed" || raw === "all" ? raw : "today";
}

function tabCount(summary: TargetSummary | null, tab: Tab): number | null {
  if (!summary || tab === "all") return null;
  return tab === "missed" ? summary.missed : summary[tab].total;
}

function Targets() {
  const params = useSearchParams();
  const tab = parseTab(params.get("tab"));
  const page = Math.max(1, Number(params.get("page")) || 1);
  const [reload, setReload] = useState(0);
  // 조회 실패 · [다시 시도]는 공통 훅 (POL-ERR-001, #168). 권한 없음(403)은 서버 문구 그대로 (T10 · T11)
  const shown = `${tab}:${page}`;
  const lines = useQueryWithRetry<Loaded>(
    () =>
      tab === "all"
        ? getGuardians(page).then((result) => ({ shown, result, kind: "all" as const }))
        : getTargets(tab, page).then((result) => ({ shown, result, kind: "targets" as const })),
    [tab, page, reload],
  );
  // 탭 숫자만 쓰므로 요약이 실패해도 목록은 보인다 (숫자만 비움)
  const counts = useQueryWithRetry(() => getTargetSummary(), [tab, page, reload]);
  // 탭 · 쪽이 바뀌면 이전 줄을 바로 숨긴다. 저장 뒤 다시 부를 때(reload)는 그대로 두어 목록이 깜빡이지 않는다
  const loaded = lines.data?.shown === shown ? lines.data : null;
  const data = loaded?.result ?? null;
  const summary = counts.data;
  // 누락 탭 기준 안내용이라 누락 탭에서만 부른다. 저장 뒤 목록을 다시 부를 때(reload) 같이 다시 읽어 지금 설정값을 보인다.
  // 실패하면 안내만 숨긴다 (#415, PR #419 리뷰)
  const settings = useQueryWithRetry(
    () => (tab === "missed" ? fetchSettings() : Promise.resolve(null)),
    [tab, reload],
  );
  const error = lines.failure;
  const heading = useRef<HTMLHeadingElement>(null);
  // [다시 시도]를 누르면 그 버튼이 사라지므로 포커스를 제목으로 옮겨 잃지 않게 한다 (PR #213 리뷰)
  const retry = () => {
    heading.current?.focus();
    lines.retry();
    counts.retry();
  };
  const [selected, setSelected] = useState<number | null>(null);
  const [panelDirty, setPanelDirty] = useState(false);
  const { leaveDialog, confirmLeave } = useLeaveConfirm(panelDirty);
  const today = todayKst();
  // 패널이 바뀌거나 닫히면 이전 입력은 사라지므로 dirty도 바로 내린다 (새 패널이 다시 알려 준다)
  const select = (guardianId: number | null) =>
    confirmLeave(() => {
      setPanelDirty(false);
      setSelected(guardianId);
    });

  const href = (t: Tab, p = 1) => `/targets?tab=${t}${p > 1 ? `&page=${p}` : ""}`;
  // 마지막보다 큰 페이지는 items가 비고 total만 온다 (K16 ⑥). 그때도 전체 수와 [이전]은 남긴다 (#326)
  const hasRows = !!data && data.items.length > 0;
  // 조회가 실패해 data가 없어도 요청한 쪽이 2 이상이면 [이전]은 남긴다. 전체 수는 data가 있을 때만 (#326)
  const prev = prevPage(page, data);

  // 제목 · 안내는 목록 카드 위에 두고, 탭 · 줄 · 쪽 넘김은 한 카드에 담는다 (디자인 캔버스, #394)
  const title = (
    <div>
      <h1 ref={heading} tabIndex={-1} className={styles.title}>
        고객관리
      </h1>
      <PageGuide screen="S-03" />
    </div>
  );

  const list = (
    <section className={styles.card}>
      <nav className={styles.tabs} aria-label="고객관리 탭">
        {TABS.map((t) => {
          const count = tabCount(summary, t.value);
          return (
            <Link
              key={t.value}
              href={href(t.value)}
              className={styles.tab}
              aria-current={t.value === tab ? "page" : undefined}
            >
              {t.label}
              {count !== null && ` ${count}`}
            </Link>
          );
        })}
      </nav>
      {tab === "missed" && settings.data && (
        <p className={styles.sortNote}>{missedGuide(settings.data.missThresholdDays)}</p>
      )}
      {/* 설정만 못 읽었을 때: 목록은 그대로 두고 안내 자리에 공통 조회 실패 + [다시 시도] (POL-ERR-001, PR #419 리뷰) */}
      {tab === "missed" && settings.failure && (
        <ErrorState
          message={settings.failure.message}
          onRetry={
            settings.failure.retry
              ? () => {
                  // [다시 시도]가 사라지므로 목록 재시도처럼 포커스를 제목으로 옮긴다 (PR #419 리뷰)
                  heading.current?.focus();
                  settings.retry();
                }
              : undefined
          }
          retrying={settings.loading}
        />
      )}
      {error && (
        <ErrorState message={error.message} onRetry={error.retry ? retry : undefined} />
      )}
      {data && !hasRows && data.total === 0 && <p className={styles.empty}>{EMPTY[tab]}</p>}
      {loaded?.kind === "all" && hasRows && (
        <>
          <p className={styles.sortNote}>이름순</p>
          <div className={styles.list}>
            {loaded.result.items.map((line) => (
              <GuardianRow key={line.guardianId} line={line} />
            ))}
          </div>
        </>
      )}
      {loaded?.kind === "targets" && hasRows && (
        <>
          <p className={styles.sortNote}>예정일이 오래 지난 순</p>
          <div className={styles.list}>
            {loaded.result.items.map((line) => (
              <TargetRow
                key={line.guardianId}
                line={line}
                today={today}
                selected={selected === line.guardianId}
                onClick={() => line.guardianId !== selected && select(line.guardianId)}
              />
            ))}
          </div>
        </>
      )}
      {/* 범위 밖 쪽 · 조회 실패 · 전체 0건이어도 2쪽 이상이면 [이전]을 남긴다 (#326) */}
      {(prev !== null || (data !== null && data.total > 0)) && (
        <nav className={styles.pager} aria-label="페이지">
          {data && data.total > 0 && <span className={styles.pagerSummary}>{pagerSummary(data)}</span>}
          {prev !== null && (
            <Link href={href(tab, prev)} className={styles.pageLink}>
              이전
            </Link>
          )}
          {data && hasRows && data.page * data.size < data.total && (
            <Link href={href(tab, data.page + 1)} className={styles.pageLink}>
              다음
            </Link>
          )}
        </nav>
      )}
    </section>
  );

  if (selected === null)
    return (
      <div className={styles.page}>
        {title}
        {list}
      </div>
    );
  return (
    <div className={styles.page}>
      {title}
      <div className={contactStyles.split}>
        {list}
        {/* key: 보호자가 바뀌면 패널을 새로 만들어 이전 보호자의 정보 · 입력 · 늦게 끝난 저장이 섞이지 않게 한다 */}
        <ContactPanel
          key={selected}
          guardianId={selected}
          onSaved={() => setReload((n) => n + 1)}
          onClose={() => select(null)}
          onDirtyChange={setPanelDirty}
        />
        {leaveDialog}
      </div>
    </div>
  );
}

export default function TargetsPage() {
  return (
    <Suspense>
      <Targets />
    </Suspense>
  );
}
