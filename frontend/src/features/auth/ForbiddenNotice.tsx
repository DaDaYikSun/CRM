import Link from "next/link";
import { buttonClassName } from "@/components/ui/Button";
import { FORBIDDEN_MESSAGE, HOME_PATH } from "./access";
import { getStaff } from "./staff";
import styles from "./ForbiddenNotice.module.css";

// 권한 없음 안내 (디자인 캔버스 NoAccess, #381). 문구는 정책 4-2 '권한 없음 (모든 역할 공통)' 하나만 쓴다 (T11).
// 버튼은 그 역할의 첫 화면으로 간다. 미용사는 대시보드도 막혀 미용으로 (화면 설계 SCR-COM-10, POL-ACC-007).
export async function ForbiddenNotice() {
  const staff = await getStaff();
  const groomer = staff?.role === "GROOMER";
  return (
    <div className={styles.wrap}>
      <div className={styles.card}>
        <span className={styles.icon}>
          <svg width="40" height="40" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.6" aria-hidden="true">
            <rect x="5" y="11" width="14" height="10" rx="2" />
            <path d="M8 11V7a4 4 0 0 1 8 0v4" />
          </svg>
        </span>
        <div role="alert">
          <h1 className={styles.title}>{FORBIDDEN_MESSAGE}</h1>
        </div>
        {staff && (
          <Link href={HOME_PATH[staff.role]} className={buttonClassName("primary")}>
            {groomer ? "미용으로 가기" : "대시보드로 가기"}
          </Link>
        )}
      </div>
    </div>
  );
}
