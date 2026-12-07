"use client";

import { useEffect } from "react";
import { Notice } from "@/components/ui/Notice";
import { RESAVED_NOTICE } from "./registerRules";

// S-08 등록 응답을 잃은 뒤 고쳐 다시 저장했을 때(409 IDEMPOTENCY_BODY_CHANGED), 저장된 보호자 상세(S-06)에 띄우는 안내 (#635).
// 주소의 ?resaved=1은 바로 지워 새로 고침 때 다시 뜨지 않게 한다 (RegisteredNotice와 같게).
export function ResavedNotice() {
  useEffect(() => {
    window.history.replaceState(null, "", window.location.pathname);
  }, []);

  return <Notice tone="info">{RESAVED_NOTICE}</Notice>;
}
