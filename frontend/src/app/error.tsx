"use client";

import { useRouter } from "next/navigation";
import { startTransition } from "react";
import { Button } from "@/components/ui/Button";
import { LOAD_FAILED_MESSAGE } from "@/lib/api/client";
import styles from "@/features/auth/ForbiddenNotice.module.css";

// 화면을 그리다 예외가 나면 흰 화면 대신 정책 4-2 '조회 실패' 문구와 [다시 시도] (#693, POL-ERR-001).
// 서버 컴포넌트에서 난 오류도 다시 받도록 refresh 뒤 reset 한다
export default function ErrorPage({ reset }: { error: Error & { digest?: string }; reset: () => void }) {
  const router = useRouter();
  return (
    <div className={styles.wrap}>
      <div className={styles.card}>
        <div role="alert">
          <h1 className={styles.title}>{LOAD_FAILED_MESSAGE}</h1>
        </div>
        <Button
          onClick={() =>
            startTransition(() => {
              router.refresh();
              reset();
            })
          }
        >
          다시 시도
        </Button>
      </div>
    </div>
  );
}
