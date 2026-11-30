"use client";

import { useRef, useState } from "react";
import { useRouter } from "next/navigation";
import { Button } from "@/components/ui/Button";
import { Notice } from "@/components/ui/Notice";
import { newIdempotencyKey } from "@/lib/api/client";
import { confirmPhone } from "@/lib/api/customer";
import { saveFailure } from "@/lib/api/failure";
import { PHONE_CHECK_COPY, guardianHref } from "./phoneCheckRules";

// S-07 번호 확인 배너 (FR-CUS-006, POL-REG-008, SCR-S07-02 · 03 · 07). 띄울지 · 문구는 phoneBannerMessage가 고른다.
// [확인함] → POST phone-confirm(확인 날짜 오늘, 상태 OK) 뒤 onConfirmed로 상세를 다시 읽어 배너가 사라진다.
// [번호 수정] → S-06 보호자 상세 (#170 정책 담당 결정). 서버도 미용사를 403으로 막는다 (NFR-SEC-002).
export function PhoneCheckBanner({
  guardianId,
  message,
  onConfirmed,
}: {
  guardianId: number;
  message: string;
  onConfirmed: () => void;
}) {
  const router = useRouter();
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  // 저장 두 번 막기: 성공할 때까지 같은 키 (K15, frontend/README.md). 본문이 없어 내용이 바뀌는 일은 없다
  const key = useRef<string | null>(null);

  async function confirm() {
    setSaving(true);
    setError(null);
    key.current ??= newIdempotencyKey();
    try {
      await confirmPhone(guardianId, { idempotencyKey: key.current });
      key.current = null;
      onConfirmed();
    } catch (e) {
      setError(saveFailure(e).message);
    } finally {
      setSaving(false);
    }
  }

  return (
    <>
      <Notice
        tone="warning"
        actions={
          <>
            <Button variant="secondary" size="sm" loading={saving} onClick={() => void confirm()}>
              {PHONE_CHECK_COPY.confirm}
            </Button>
            <Button variant="secondary" size="sm" disabled={saving} onClick={() => router.push(guardianHref(guardianId))}>
              {PHONE_CHECK_COPY.edit}
            </Button>
          </>
        }
      >
        {message}
      </Notice>
      {error && <Notice tone="danger">{error}</Notice>}
    </>
  );
}
