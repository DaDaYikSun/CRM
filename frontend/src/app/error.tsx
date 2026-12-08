"use client";

import Link from "next/link";
import { buttonClassName } from "@/components/ui/Button";
import { ErrorState } from "@/components/ui/ErrorState";

// 화면을 그리다 예외가 나면 보이는 화면 (#693). 문구는 정책 4-2 조회 실패 문구를 그대로 쓴다.
export default function GlobalError({ reset }: { error: Error; reset: () => void }) {
  return (
    <div style={{ maxWidth: 480, margin: "80px auto", display: "grid", gap: 16, justifyItems: "start" }}>
      <ErrorState onRetry={reset} />
      <Link href="/" className={buttonClassName("secondary")}>
        처음으로 가기
      </Link>
    </div>
  );
}
