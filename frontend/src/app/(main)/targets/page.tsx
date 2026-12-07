"use client";

import { Suspense, useCallback, useRef, useState, type CSSProperties } from "react";
import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { Button } from "@/components/ui/Button";
import { ErrorState } from "@/components/ui/ErrorState";
import { Pagination } from "@/components/ui/Pagination";
import { PageGuide } from "@/components/ui/PageGuide";
import { SegmentedControl } from "@/components/ui/SegmentedControl";
import { Toast } from "@/components/ui/Toast";
import {
  getTargetSummary,
  getTargets,
  type TargetFilter,
  type TargetLine,
  type TargetListTab,
  type TargetSummary,
} from "@/lib/api/target";
import { fetchSettings, getGuardians, type GuardianListLine } from "@/lib/api/customer";
import type { PageData } from "@/types/common";
import { useLeaveConfirm } from "@/lib/hooks/useLeaveConfirm";
import { useQueryWithRetry } from "@/lib/hooks/useQueryWithRetry";
import { todayKst } from "@/lib/utils/date";
import { TargetRow } from "@/features/target/TargetRow";
import { GuardianRow } from "@/features/target/GuardianRow";
import { TARGET_LIST_COPY, closesAfterSave, missedGuide, nextGuardian, pagerSummary } from "@/features/target/lineInfo";
import styles from "@/features/target/target.module.css";
import { ContactPanel } from "@/features/contact/ContactPanel";
import contactStyles from "@/features/contact/contact.module.css";

// S-03 고객관리 (예전 '연락 대상', #463). 연락 대상 탭(오늘 · 이번 주 · 누락)에 모든 보호자를 보는 '전체' 탭을 더했다.
// '전체'는 보호자 단위 이름순 10명씩이고 줄을 누르면 보호자 상세로 간다. 목록은 한 쪽에 10개 (서버가 정함).
// 아래는 연락 대상 탭 설명 (FR-TGT-001 ~ 003). 문구는 정책 4-2 · 4-4, 배치는 화면 설계 SCR-S03.
// 오늘 · 이번 주는 서버가 한국 시간으로 판단한다 (POL-TGT-001). ?tab= 으로 탭을 연다 (대시보드 카드 #156).
// 줄을 누르면 같은 카드 안 오른쪽에 그 줄 높이부터 연락 패널(S-04, #153)이 펼쳐진다 (#535). 좁은 화면은 줄 바로 아래.
// 한 번에 하나, 펼친 줄을 다시 누르면 닫는다.
// 저장하면 목록 · 탭 숫자를 다시 부른다.
// 패널에 저장하지 않은 입력이 있으면 다른 보호자 줄 · [닫기] · 링크에 나가기 경고 (FR-COM-003, #243).
// 줄 클릭은 링크가 아니라 훅이 자동으로 못 잡으므로 confirmLeave로 감싼다.
// 완료됨 탭 · 서비스 · 누락 기간 거르기 · 오늘 진행 · 저장 뒤 다음 보호자는 FR-TGT-005 (#440). 거르기는 ?service= · ?period= 로 남긴다.
type Tab = TargetListTab | "all";
type Service = NonNullable<TargetFilter["service"]> | "all";
type Period = NonNullable<TargetFilter["period"]> | "all";
type Loaded =
  | { shown: string; kind: "all"; result: PageData<GuardianListLine> }
  | { shown: string; kind: "targets"; result: PageData<TargetLine> };

const EMPTY: Record<Tab, string> = {
  today: "오늘 연락할 아이가 없습니다. 이번 주 탭에서 미리 연락할 수 있습니다.",
  week: "이번 주 연락할 아이가 없습니다.",
  missed: "누락된 아이가 없습니다.",
  done: TARGET_LIST_COPY.emptyDone,
  all: "아직 기록이 없습니다.", // 정책 4장에 없는 빈 상태라 POL-ERR-008 공통 문구
};
const PANEL_ID = "contact-panel";
// '전체'를 맨 앞에 두되, 주소에 탭이 없으면 처음은 '오늘' (#579, 류다연 결정 2026-12-04)
const TABS: { value: Tab; label: string }[] = [
  { value: "all", label: "전체" },
  { value: "today", label: "오늘" },
  { value: "week", label: "이번 주(월~일)" },
  { value: "missed", label: "누락" },
  { value: "done", label: "완료됨" },
];

function parseTab(raw: string | null): Tab {
  return raw === "week" || raw === "missed" || raw === "done" || raw === "all" ? raw : "today";
}

function parseService(raw: string | null): Service {
  return raw === "vaccine" || raw === "grooming" ? raw : "all";
}

function parsePeriod(raw: string | null): Period {
  return raw === "3m" || raw === "6m" ? raw : "all";
}

function tabCount(summary: TargetSummary | null, tab: Tab): number | null {
  if (!summary || tab === "all" || tab === "done") return null;
  return tab === "missed" ? summary.missed : summary[tab].total;
}

/** 다음 보호자 추천에 그 목록 조건 키를 붙인다. 조건이 바뀌면 키가 달라져 버튼이 사라진다 (PR #517 CodeRabbit 리뷰) */
function withKey<T extends object>(g: T | null, key: string): (T & { key: string }) | null {
  return g && { ...g, key };
}

function Targets() {
  const params = useSearchParams();
  const tab = parseTab(params.get("tab"));
  const page = Math.max(1, Number(params.get("page")) || 1);
  const service = parseService(params.get("service"));
  const period = tab === "missed" ? parsePeriod(params.get("period")) : "all";
  const router = useRouter();
  const [reload, setReload] = useState(0);
  // 조회 실패 · [다시 시도]는 공통 훅 (POL-ERR-001, #168). 권한 없음(403)은 서버 문구 그대로 (T10 · T11)
  const shown = `${tab}:${page}:${service}:${period}`;
  const filter: TargetFilter = {
    service: service === "all" ? undefined : service,
    period: period === "all" ? undefined : period,
  };
  const lines = useQueryWithRetry<Loaded>(
    () =>
      tab === "all"
        ? getGuardians(page).then((result) => ({ shown, result, kind: "all" as const }))
        : getTargets(tab, page, filter).then((result) => ({ shown, result, kind: "targets" as const })),
    [tab, page, service, period, reload],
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
  // 저장 응답이 늦게 와도 지금 열린 패널을 보고 닫을지 정한다: 콜백이 잡은 selected는 옛 값일 수 있다 (PR #681 리뷰)
  const selectedRef = useRef(selected);
  selectedRef.current = selected;
  // 저장 뒤 열 수 있는 다음 보호자 (#440). 자동으로 열지 않는다: 저장 안내를 읽을 수 있게. 저장하면 패널은 닫고 버튼만 남긴다 (#680)
  const [next, setNext] = useState<{ guardianId: number; guardianName: string; key: string } | null>(null);
  // 연락 결과 저장 안내 (정책 4-2). 패널을 닫아도 보이게 페이지에 둔다 (#680)
  const [toast, setToast] = useState<string | null>(null);
  // 다음 보호자 조회의 세대: 보호자를 고르거나 목록 조건이 바뀌면 옛 응답을 버린다 (PR #517 CodeRabbit 리뷰)
  const nextTicket = useRef(0);
  const listKey = `${tab}|${page}|${service}|${period}`;
  const listKeyRef = useRef(listKey);
  listKeyRef.current = listKey;
  const [panelDirty, setPanelDirty] = useState(false);
  const [panelBusy, setPanelBusy] = useState(false);
  // 저장 · 문자 보내기 중에 필터를 바꿨으면, 주소가 늦게 바뀌어 그때 작업이 끝나 있어도 패널을 남긴다 (PR #600 CodeRabbit 리뷰)
  const [keepPanelOnFilter, setKeepPanelOnFilter] = useState(false);
  // 패널을 닫으며 입력 상태를 비운다. [나가기]로 승인한 이동(탭 링크 포함)도 이것부터 부른다
  const clearPanel = useCallback(() => {
    setKeepPanelOnFilter(false);
    setPanelDirty(false);
    setPanelBusy(false);
    setNext(null);
    nextTicket.current++;
    setSelected(null);
  }, []);
  const { leaveDialog, confirmLeave } = useLeaveConfirm(panelDirty, clearPanel);
  const today = todayKst();
  // 패널이 바뀌거나 닫히면 이전 입력은 사라지므로 dirty도 바로 내린다 (새 패널이 다시 알려 준다)
  const select = (guardianId: number | null) =>
    confirmLeave(() => {
      setKeepPanelOnFilter(false);
      setPanelDirty(false);
      setPanelBusy(false);
      setNext(null);
      nextTicket.current++;
      setSelected(guardianId);
    });

  // 탭 · 서비스 · 누락 기간을 바꾸면 연 패널을 닫는다 (#566 · #598): 이전 탭의 보호자가 새 탭 목록 위에 남지 않게.
  // 탭 링크는 입력 중이면 나가기 확인을 거치고 [나가기]에서 clearPanel이 이미 비운다. 브라우저 [뒤로] · [앞으로]는 확인 창이 없으니
  // 입력 중이면 패널과 입력을 그대로 둔다 (PR #569 리뷰, FR-COM-003). 저장 · 문자 보내기 중에도 결과 안내가 사라지지 않게 둔다
  // (줄 다시 누르기와 같은 기준, PR #536 · #569 리뷰). 서비스 · 누락 기간 버튼으로 목록이 바뀔 때도 같다 (#598)
  const filterKey = `${tab}|${service}|${period}`;
  const [shownFilter, setShownFilter] = useState(filterKey);
  if (shownFilter !== filterKey) {
    setShownFilter(filterKey);
    if (keepPanelOnFilter) setKeepPanelOnFilter(false);
    else if (!panelDirty && !panelBusy) {
      setSelected(null);
      setPanelBusy(false);
      setNext(null);
      nextTicket.current++;
    }
  }

  // 서비스 · 누락 기간 바꾸기 (#598). 입력 중이면 나가기 경고(FR-COM-003). 저장 · 문자 보내기 중이면 경고 없이 목록만 바꾸고
  // 패널은 위 기준으로 남겨 결과 안내가 사라지지 않게 한다 (PR #600 CodeRabbit 리뷰)
  const changeFilter = (to: string) => {
    if (!panelBusy) {
      setKeepPanelOnFilter(false); // 작업 중 같은 필터를 다시 눌러 남은 표시를 지운다 (PR #600 리뷰)
      return confirmLeave(() => router.push(to));
    }
    setKeepPanelOnFilter(true);
    router.push(to);
  };

  // 탭을 바꾸면 거르기는 서비스만 남긴다 (누락 기간은 누락 탭에서만)
  const href = (t: Tab, p = 1, s: Service = service, per: Period = period) => {
    const q = new URLSearchParams({ tab: t });
    if (p > 1) q.set("page", String(p));
    if (t !== "all" && s !== "all") q.set("service", s);
    if (t === "missed" && per !== "all") q.set("period", per);
    return `/targets?${q.toString()}`;
  };
  // 마지막보다 큰 페이지는 items가 비고 total만 온다 (K16 ⑥). 그때도 전체 수와 [이전]은 남긴다 (#326)
  const hasRows = !!data && data.items.length > 0;
  // 조회가 실패해 data가 없어도 요청한 쪽이 2 이상이면 [이전]은 남긴다. 전체 수는 data가 있을 때만 (#326)

  const rows = loaded?.kind === "targets" && hasRows ? loaded.result.items : [];
  const selIdx = rows.findIndex((l) => l.guardianId === selected);
  // key: 보호자가 바뀌면 패널을 새로 만들어 이전 보호자의 정보 · 입력 · 늦게 끝난 저장이 섞이지 않게 한다
  const panel = selected !== null && (
    <div id={PANEL_ID} className={contactStyles.expand}>
      <ContactPanel
        key={selected}
        guardianId={selected}
        onSaved={(savedMessage) => {
          // 저장 응답이 왔을 때 저장한 보호자의 패널이 아직 열려 있는지. 닫기 전에 읽는다 (PR #681 리뷰)
          const openGuardian = selectedRef.current;
          setReload((n) => n + 1);
          // 연락 결과 저장이면 안내는 페이지 알림으로 (#680). 다음 보호자 버튼은 아래에서 남긴다
          if (savedMessage !== undefined) setToast(savedMessage);
          // 패널은 저장한 보호자의 것이 아직 열려 있을 때만 닫는다. 그 사이 연 다른 보호자의 입력은 지킨다 (FR-COM-003, PR #681 리뷰)
          if (closesAfterSave(savedMessage, selected, openGuardian)) {
            setPanelDirty(false);
            setPanelBusy(false);
            setSelected(null);
          }
          // 그 사이 다른 보호자를 열었거나 패널을 닫았으면 다음 보호자 버튼을 다시 띄우지 않는다 (PR #681 CodeRabbit 리뷰)
          if (openGuardian !== selected) return;
          // 저장한 보호자 다음의 아직 처리 안 한 줄 (#440). 이 쪽에 없고 다음 쪽이 있으면 다음 쪽 맨 앞부터 (PR #517 CodeRabbit 리뷰)
          const r = loaded?.kind === "targets" ? loaded.result : null;
          const here = r ? nextGuardian(r.items, selected) : null;
          const ticket = ++nextTicket.current;
          const key = listKey;
          setNext(withKey(here, key));
          if (r && !here && tab !== "all" && r.page * r.size < r.total) {
            getTargets(tab, page + 1, filter)
              .then((more) => ticket === nextTicket.current && key === listKeyRef.current && setNext(withKey(nextGuardian(more.items, null), key)))
              .catch(() => ticket === nextTicket.current && key === listKeyRef.current && setNext(null));
          }
        }}
        onClose={() => select(null)}
        onDirtyChange={setPanelDirty}
        onBusyChange={setPanelBusy}
      />
    </div>
  );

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
      {tab !== "all" && (
        <div className={styles.filters}>
          <SegmentedControl<Service>
            label="서비스"
            options={[
              { value: "all", label: "전체" },
              { value: "vaccine", label: "접종" },
              { value: "grooming", label: "미용" },
            ]}
            value={service}
            onChange={(s) => changeFilter(href(tab, 1, s))}
          />
          {tab === "missed" && (
            <SegmentedControl<Period>
              label="누락 기간"
              options={[
                { value: "all", label: "전체" },
                { value: "3m", label: "최근 3개월" },
                { value: "6m", label: "최근 6개월" },
              ]}
              value={period}
              onChange={(per) => changeFilter(href(tab, 1, service, per))}
            />
          )}
        </div>
      )}
      {tab === "today" && summary && (
        <div className={styles.progress}>
          <span>{TARGET_LIST_COPY.todayProgress(summary.todayHouseholds)}</span>
          <progress
            max={Math.max(1, summary.todayHouseholds.total)}
            value={summary.todayHouseholds.done}
            aria-label={TARGET_LIST_COPY.todayProgress(summary.todayHouseholds)}
          />
        </div>
      )}
      {next && next.key === listKey && (
        <div className={styles.nextGuardian}>
          <Button size="sm" variant="secondary" onClick={() => select(next.guardianId)}>
            {TARGET_LIST_COPY.openNext(next.guardianName)}
          </Button>
        </div>
      )}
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
      {rows.length > 0 && <p className={styles.sortNote}>예정일이 오래 지난 순</p>}
      {/* 줄과 연락 패널을 한 판에 그린다. 패널은 늘 이 판의 마지막 자식이라 자리(오른쪽 · 줄 아래 · 목록 위)가 바뀌어도
          새로 만들어지지 않아 입력이 남는다 (PR #536 리뷰). 자리는 CSS(grid 줄 번호 · flex order)로만 옮긴다.
          넓은 화면: 오른쪽 칸에서 고른 줄 높이부터. 좁은 화면: 고른 줄 바로 아래. 목록에 없으면(다른 탭 · 다음 쪽 · 재조회 실패) 맨 위 */}
      {(rows.length > 0 || panel) && (
        <div
          className={`${styles.list} ${contactStyles.board} ${selIdx >= 0 ? contactStyles.attached : ""}`}
          style={{ "--rows": rows.length } as CSSProperties}
        >
          {rows.map((line, i) => (
            <div key={line.guardianId} style={{ gridRow: i + 1, order: i * 2 }}>
              <TargetRow
                line={line}
                today={today}
                selected={selected === line.guardianId}
                panelId={PANEL_ID}
                onClick={() =>
                  line.guardianId === selected
                    ? !panelBusy && select(null) // 저장 · 문자 보내기 중에는 줄 다시 누르기로 닫지 않는다 (결과 안내 · 재시도 키를 지킴, PR #536 리뷰)
                    : select(line.guardianId)
                }
              />
            </div>
          ))}
          {panel && (
            <div
              className={contactStyles.slot}
              style={selIdx >= 0 ? { gridRow: "1 / -1", order: selIdx * 2 + 1 } : { order: -1 }}
            >
              {panel}
            </div>
          )}
        </div>
      )}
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
      {/* 범위 밖 쪽 · 조회 실패여도 2쪽 이상이면 [이전]을 남긴다 (#326). 쪽은 주소 ?page=에 남긴다 (#549) */}
      <Pagination
        page={data?.page ?? page}
        total={data ? data.total : null}
        size={data?.size ?? 1}
        href={(p) => href(tab, p)}
        summary={data && data.total > 0 ? pagerSummary(data) : undefined}
        label="페이지"
      />
    </section>
  );

  return (
    <div className={styles.page}>
      {title}
      {list}
      {leaveDialog}
      {toast && <Toast message={toast} onClose={() => setToast(null)} />}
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
