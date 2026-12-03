import Link from "next/link";
import { Badge } from "@/components/ui/Badge";
import type { SearchItem } from "@/lib/api/search";
import { ageLabel } from "./age";
import styles from "./search.module.css";

// 결과 한 줄 (SCR-S05-02). 무지개다리 아이는 나이 대신 '무지개다리' 배지만 보인다 (회색 처리 · 정리는 초안 21).
export function SearchResultRow({
  item,
  compact = false,
  onOpen,
}: {
  item: SearchItem;
  compact?: boolean;
  /** 눌러서 아이 상세로 갈 때 (최근 본 아이, #442) */
  onOpen?: (item: SearchItem) => void;
}) {
  const rainbow = item.status === "RAINBOW";
  return (
    <Link
      href={`/pets/${item.petId}`}
      className={compact ? `${styles.row} ${styles.compact}` : styles.row}
      onClick={() => onOpen?.(item)}
    >
      <span className={styles.name}>{item.petName}</span>
      <span className={styles.meta}>
        {item.guardianName} · {item.phoneLast4} · {item.breedName}
        {!rainbow && ` · ${ageLabel(item.birthDate)}`}
      </span>
      {rainbow && <Badge>무지개다리</Badge>}
      {item.birthDateEstimated && !rainbow && <Badge>생년월일 추정</Badge>}
      {!compact && item.siblingNames.length > 0 && (
        <span className={styles.sibling}>같은 집 {item.siblingNames.join(", ")}</span>
      )}
    </Link>
  );
}
