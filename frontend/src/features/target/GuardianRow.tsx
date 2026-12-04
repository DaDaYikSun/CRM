import Link from "next/link";
import { Badge } from "@/components/ui/Badge";
import { CautionTag } from "@/components/ui/CautionTag";
import type { GuardianListLine } from "@/lib/api/customer";
import { tagText } from "./lineInfo";
import styles from "./target.module.css";

// 고객관리 '전체' 탭 한 줄 = 보호자 한 명 (#463). 누르면 보호자 상세(S-06)로, 아이 이름을 누르면 아이 상세(S-07)로 간다 (#581): 연락할 게 없는 보호자도 많아 패널이 아니다.
// 무지개다리 아이는 회색 · '무지개다리' 배지 (POL-END-002), '연락 원치 않음'은 연락 대상 줄과 같은 태그.
export function GuardianRow({ line }: { line: GuardianListLine }) {
  const bodyId = `guardian-row-${line.guardianId}-body`;
  return (
    <div className={styles.row}>
      {/* 줄 전체를 덮는 보호자 상세 링크. 링크 안에 링크를 넣을 수 없어 아이 이름 링크(S-07)만 그 위에서 눌리게 한다 (#581, 연락 대상 줄 #564와 같은 방식) */}
      <Link href={`/guardians/${line.guardianId}`} className={styles.rowHit} aria-label={`${line.name} ${line.phoneLast4}`}
        // 줄 링크 밖으로 나온 태그 · 아이 · 무지개다리 · 다음 예정일을 예전처럼 함께 읽는다 (PR #587 리뷰, #565와 같음)
        aria-describedby={bodyId} />
      <div className={`${styles.rowMain} ${styles.passThrough}`}>
        <span className={styles.guardian}>
          <strong>{line.name}</strong>
          <span className={styles.phone}>{line.phoneLast4}</span>
        </span>
        <span id={bodyId} className={styles.body}>
          {line.noContact && (
            <span className={styles.lineTags}>
              <CautionTag label={tagText("NO_CONTACT", null)} severe />
            </span>
          )}
          <span className={styles.pets}>
            {line.pets.map((p) => (
              <span key={p.petId} className={`${styles.pet} ${p.status === "RAINBOW" ? styles.rainbowPet : ""}`}>
                <Link href={`/pets/${p.petId}`} className={`${styles.petName} ${styles.nameLink}`}>{p.name}</Link>
                {p.status === "RAINBOW" && <Badge tone="neutral">무지개다리</Badge>}
              </span>
            ))}
          </span>
          {line.nextDueDate && <span className={styles.meta}>다음 예정일 {line.nextDueDate}</span>}
        </span>
      </div>
    </div>
  );
}
