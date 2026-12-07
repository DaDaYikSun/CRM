/**
 * 글자 수를 서버(`codePointCount`)처럼 코드 포인트로 센다: 이모지도 한 글자 (POL-DATA-010, #653).
 * 입력칸 `maxLength`는 UTF-16으로 세어 이모지를 두 글자로 보므로 메모 칸에는 쓰지 않는다.
 */
export function charCount(text: string): number {
  return [...text].length;
}

/**
 * 입력칸에서 max 글자를 넘으면 새로 들어온 부분만 남는 칸만큼 자른다 (`maxLength` 대신, 코드 포인트 기준).
 * 앞뒤 같은 부분(기존 글)은 그대로 두어, 맨 앞에 붙여 넣어도 기존 메모가 사라지지 않는다 (PR #658 리뷰).
 * shortcut: 잘린 경우 커서가 글 끝으로 간다, 불편하다는 말이 나오면 selectionStart로 커서를 되돌린다.
 */
export function clipChars(prev: string, next: string, max: number): string {
  const b = [...next];
  if (b.length <= max) return next;
  const a = [...prev];
  let head = 0;
  while (head < a.length && head < b.length && a[head] === b[head]) head++;
  let tail = 0;
  while (tail < a.length - head && tail < b.length - head && a[a.length - 1 - tail] === b[b.length - 1 - tail]) tail++;
  const room = Math.max(0, max - head - tail);
  return [...b.slice(0, head), ...b.slice(head, b.length - tail).slice(0, room), ...b.slice(b.length - tail)].join("");
}
