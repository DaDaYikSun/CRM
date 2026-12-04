import Link from "next/link";
import styles from "./dashboard.module.css";

// CMP-U06 StatCard (컴포넌트 설계 3-2): 대시보드 숫자 카드. 누르면 그 탭으로 간다 (SCR-S02-07).
// 로딩이면 숫자 자리에 스켈레톤을 그린다 (SCR-S02-03). 로딩 글자는 페이지가 한 번만 읽어 준다.
// 모양은 디자인 캔버스 Main (#394): 오늘은 파란 카드, 이번 주는 흰 카드, 누락은 붉은 카드. 글자는 todayCards.ts 그대로.
export type StatCardTone = "primary" | "default" | "danger";

export type StatCardProps =
  | { label: string; loading: true }
  | {
      label: string;
      value: string;
      href: string;
      linkLabel: string;
      tone?: StatCardTone;
      /** 0~1. 있으면 숫자 아래 진행 막대를 그린다 (글자 없이 모양만, 화면 읽기에서 숨김) */
      progress?: number | null;
      /** 막대 아래 작은 한 줄 (이번 주 집 단위 진행, #446) */
      note?: string | null;
      loading?: false;
    };

const TONE_CLASS: Record<StatCardTone, string> = {
  primary: styles.tonePrimary,
  default: "",
  danger: styles.toneDanger,
};

/** "12마리 중 5마리 처리"를 글자는 그대로 두고 숫자만 크게 그린다. 첫 숫자는 크게, 다음 숫자는 중간 크기 */
function Figure({ value }: { value: string }) {
  return (
    <strong className={styles.figure}>
      {value.split(/(\d+)/).map((part, i) => {
        if (part === "") return null;
        // split의 홀수 칸이 숫자. 첫 숫자(i === 1)가 대상 수
        if (i % 2 === 1) {
          return (
            <span key={i} className={i === 1 ? styles.bigNum : styles.subNum}>
              {part}
            </span>
          );
        }
        return (
          <span key={i} className={styles.unit}>
            {part}
          </span>
        );
      })}
    </strong>
  );
}

export function StatCard(props: StatCardProps) {
  const { label } = props;
  if (props.loading) {
    return (
      <div className={styles.todayCard} aria-hidden="true">
        <span className={styles.todayLabel}>{label}</span>
        <span className={styles.skeleton} />
      </div>
    );
  }
  const tone = props.tone ?? "default";
  const progress = props.progress;
  return (
    <Link
      href={props.href}
      className={`${styles.todayCard} ${styles.link} ${TONE_CLASS[tone]}`}
    >
      <span className={styles.todayLabel}>{label}</span>
      <Figure value={props.value} />
      {progress !== undefined && progress !== null && (
        <span className={styles.track} aria-hidden="true">
          <span
            className={styles.fill}
            style={{ width: `${Math.round(progress * 100)}%` }}
          />
        </span>
      )}
      {props.note && <span className={styles.note}>{props.note}</span>}
      <span className={styles.more}>
        {props.linkLabel}
        <span aria-hidden="true"> →</span>
      </span>
    </Link>
  );
}
