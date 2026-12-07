"use client";

import { useCallback, useRef, useState } from "react";
import { newIdempotencyKey } from "@/lib/api/client";
import { saveFailure, type Failure } from "@/lib/api/failure";

// 저장 + 실패 + [다시 시도] (FR-COM-001, POL-ERR-002, K15, #168).
// - 입력 값은 화면 상태에 그대로 둔다. 이 훅은 입력을 건드리지 않는다
// - 자동으로 다시 부르지 않는다. [다시 시도]는 사람이 누른다
// - 저장 두 번 막기 키: 같은 입력을 다시 보내면 같은 키(서버가 첫 요청을 이미 저장했으면 같은 응답을 돌려준다),
//   입력이 바뀌었으면 새 키(응답을 잃은 뒤 고친 입력이 새로 저장되게, PR #213 리뷰). 성공하면 새 키.
//   서버는 같은 키 · 다른 본문을 409로 막으므로(#475) 이 훅은 덮어쓰는 저장(PUT 설정값)에 맞다. 새로 만드는 저장(POST)에서
//   고친 입력을 새 키로 보내면 하나가 더 생기니, 두 번 생기면 안 되는 등록은 성공할 때까지 같은 키를 쓴다 (RegisterForm, #635).
//   이 훅으로 새로 만들 때는 input을 넘기지 않는다: 비교할 입력이 없으면 성공할 때까지 같은 키 (품종 추가, PR #656 리뷰)
//
//   const { save, saving, failure } = useSave();
//   const onSubmit = () => save((key) => createGuardian(input, key), input).then((r) => r && router.push(...));
//   {failure && <ErrorState message={failure.message} onRetry={failure.retry ? onSubmit : undefined} retrying={saving} />}
const UNCOMPARABLE = "\u0000uncomparable";

/** 입력을 비교용 문자열로. 없으면 null, BigInt · 순환 참조처럼 JSON으로 못 바꾸면 UNCOMPARABLE (예외를 밖으로 내지 않는다) */
function fingerprintOf(input: unknown): string | null {
  if (input === undefined) return null;
  try {
    return JSON.stringify(input);
  } catch {
    return UNCOMPARABLE;
  }
}

export function useSave() {
  const key = useRef<string>(newIdempotencyKey());
  /** 지금 키로 보낸 입력 (JSON). 다른 입력이면 키를 새로 만든다 */
  const keyInput = useRef<string | null>(null);
  const busy = useRef(false);
  const [saving, setSaving] = useState(false);
  const [failure, setFailure] = useState<Failure | null>(null);

  /** 성공하면 결과, 실패하면 undefined (failure에 담긴다). 저장 중이면 아무것도 안 한다 */
  const save = useCallback(
    async <T>(request: (idempotencyKey: string) => Promise<T>, input?: unknown): Promise<T | undefined> => {
      if (busy.current) return undefined;
      const fingerprint = fingerprintOf(input);
      // 비교할 수 없는 입력(직렬화 실패)이면 늘 새 키: 옛 응답을 잘못 돌려받는 것보다 안전하다 (PR #213 리뷰)
      if (fingerprint === UNCOMPARABLE || (keyInput.current !== null && fingerprint !== keyInput.current)) {
        key.current = newIdempotencyKey();
      }
      keyInput.current = fingerprint;
      busy.current = true;
      setSaving(true);
      setFailure(null);
      try {
        const result = await request(key.current);
        key.current = newIdempotencyKey();
        keyInput.current = null;
        return result;
      } catch (error) {
        setFailure(saveFailure(error));
        return undefined;
      } finally {
        busy.current = false;
        setSaving(false);
      }
    },
    [],
  );

  const clearFailure = useCallback(() => setFailure(null), []);
  /** 다른 저장(예: 기본 문구로 되돌리기)이 같은 값을 바꿨을 때 부른다. 다음 저장은 같은 입력이라도 새 키로 보낸다 (PR #313 리뷰) */
  const renewKey = useCallback(() => {
    key.current = newIdempotencyKey();
    keyInput.current = null;
  }, []);
  return { save, saving, failure, clearFailure, renewKey };
}
