"use client";

import { useState } from "react";
import { OptionSettings } from "@/features/admin/rules/OptionSettings";
import { ThresholdSettings } from "@/features/admin/rules/ThresholdSettings";
import { useLeaveConfirm } from "@/lib/hooks/useLeaveConfirm";

// B-03 기준값 · 선택지 (FR-ADM-004 · 005). 기준값은 #175, 선택지는 #182. 관리자만 (admin/layout.tsx, 서버도 막는다 NFR-SEC-002).
// 두 부분의 저장 안 한 입력을 모아 나가기 확인 창을 하나만 띄운다 (PR #256 리뷰).
export default function SettingsPage() {
  const [thresholdDirty, setThresholdDirty] = useState(false);
  const [optionDirty, setOptionDirty] = useState(false);
  const { leaveDialog } = useLeaveConfirm(thresholdDirty || optionDirty);
  return (
    <>
      {leaveDialog}
      <ThresholdSettings onDirtyChange={setThresholdDirty} />
      <OptionSettings onDirtyChange={setOptionDirty} />
    </>
  );
}
