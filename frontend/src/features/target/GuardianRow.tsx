import Link from "next/link";
import { Badge } from "@/components/ui/Badge";
import { CautionTag } from "@/components/ui/CautionTag";
import type { GuardianListLine } from "@/lib/api/customer";
import { tagText } from "./lineInfo";
import styles from "./target.module.css";

// 고객관리 '전체' 탭 한 줄 = 보호자 한 명 (#463). 누르면 보호자 상세(S-06)로 간다: 연락할 게 없는 보호자도 많아 패널이 아니다.
// 무지개다리 아이는 회색 · '무지개다리' 배지 (POL-END-002), '연락 원치 않음'은 연락 대상 줄과 같은 태그.
export function GuardianRow({ line }: { line: GuardianListLine }) {
  return (
    <div className={styles.row}>
      <Link href={`/guardians/${line.guardianId}`} className={styles.rowMain}>
        <span className={styles.guardian}>
          <strong>{line.name}</strong>
          <span className={styles.phone}>{line.phoneLast4}</span>
        </span>
        <span className={styles.body}>
          {line.noContact && (
            <span className={styles.lineTags}>
              <CautionTag label={tagText("NO_CONTACT", null)} severe />
            </span>
          )}
          <span className={styles.pets}>
            {line.pets.map((p) => (
              <span key={p.petId} className={`${styles.pet} ${p.status === "RAINBOW" ? styles.rainbowPet : ""}`}>
                <span className={styles.petName}>{p.name}</span>
                {p.status === "RAINBOW" && <Badge tone="neutral">무지개다리</Badge>}
              </span>
            ))}
          </span>
          {line.nextDueDate && <span className={styles.meta}>다음 예정일 {line.nextDueDate}</span>}
        </span>
      </Link>
    </div>
  );
}
