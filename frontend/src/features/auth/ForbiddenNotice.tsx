import Link from "next/link";
import type { ReactNode } from "react";
import { buttonClassName } from "@/components/ui/Button";
import { FORBIDDEN_MESSAGE, HOME_PATH, NOT_FOUND_MESSAGE } from "./access";
import { getStaff } from "./staff";
import styles from "./ForbiddenNotice.module.css";

// 권한 없음 안내 (디자인 캔버스 NoAccess, #381). 문구는 정책 4-2 '권한 없음 (모든 역할 공통)' 하나만 쓴다 (T11).
// 버튼은 그 역할의 첫 화면으로 간다. 미용사는 대시보드도 막혀 미용으로 (화면 설계 SCR-COM-10, POL-ACC-007).
// 없는 주소(#693)도 같은 카드 · 같은 버튼을 쓰고 문구 · 아이콘만 다르다.
async function HomeNotice({ message, icon }: { message: string; icon: ReactNode }) {
  const staff = await getStaff();
  const groomer = staff?.role === "GROOMER";
  return (
    <div className={styles.wrap}>
      <div className={styles.card}>
        <span className={styles.icon}>{icon}</span>
        <div role="alert">
          <h1 className={styles.title}>{message}</h1>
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

export function ForbiddenNotice() {
  return (
    <HomeNotice
      message={FORBIDDEN_MESSAGE}
      icon={
        <svg width="40" height="40" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.6" aria-hidden="true">
          <rect x="5" y="11" width="14" height="10" rx="2" />
          <path d="M8 11V7a4 4 0 0 1 8 0v4" />
        </svg>
      }
    />
  );
}

export function NotFoundNotice() {
  return (
    <HomeNotice
      message={NOT_FOUND_MESSAGE}
      icon={
        <svg width="40" height="40" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.6" aria-hidden="true">
          <circle cx="11" cy="11" r="7" />
          <path d="m20 20-3.5-3.5" />
        </svg>
      }
    />
  );
}
