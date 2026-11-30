"use client";

import type { ContactResult } from "@/lib/api/contact";
import { RESULT_LABEL, RESULTS } from "./contactRules";
import styles from "./contact.module.css";

// CMP ResultButton (컴포넌트 설계): 연락 결과 5가지 버튼 묶음 (POL-CNT-002). 고른 버튼은 aria-pressed.
export function ResultButtons({
  label,
  value,
  onChange,
  disabled = false,
}: {
  label: string;
  value: ContactResult | undefined;
  onChange: (result: ContactResult) => void;
  /** 저장 중에는 결과를 고정한다 (PR #310 리뷰) */
  disabled?: boolean;
}) {
  return (
    <div role="group" aria-label={label} className={styles.results}>
      {RESULTS.map((r) => (
        <button
          key={r}
          type="button"
          className={styles.result}
          aria-pressed={value === r}
          disabled={disabled}
          onClick={() => onChange(r)}
        >
          {RESULT_LABEL[r]}
        </button>
      ))}
    </div>
  );
}
