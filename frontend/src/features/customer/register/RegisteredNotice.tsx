"use client";

import { useCallback, useEffect, useState } from "react";
import { Notice } from "@/components/ui/Notice";
import { Toast } from "@/components/ui/Toast";
import { REGISTERED_TOAST, REGISTER_COPY } from "./registerRules";

// S-08 저장 뒤 S-07로 와서 띄우는 등록 안내 (SCR-S08-07, 정책 4-2 · 4-4 S-08 '저장 뒤', #318).
// 주소의 ?registered=1은 바로 지워 새로 고침 때 다시 뜨지 않게 한다.
export function RegisteredNotice() {
  const [toast, setToast] = useState(true);
  const closeToast = useCallback(() => setToast(false), []);

  useEffect(() => {
    window.history.replaceState(null, "", window.location.pathname);
  }, []);

  return (
    <>
      {toast && <Toast message={REGISTERED_TOAST} onClose={closeToast} />}
      <Notice tone="info">{REGISTER_COPY.afterSave}</Notice>
    </>
  );
}
