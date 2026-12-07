/**
 * 글자 수를 서버(`codePointCount`)처럼 코드 포인트로 센다: 이모지도 한 글자 (POL-DATA-010, #653).
 * 입력칸 `maxLength`는 UTF-16으로 세어 이모지를 두 글자로 보므로 메모 칸에는 쓰지 않는다.
 */
export function charCount(text: string): number {
  return [...text].length;
}

/** 입력칸에서 max 글자를 넘는 뒷부분을 자른다 (`maxLength` 대신, 코드 포인트 기준) */
export function clipChars(text: string, max: number): string {
  return charCount(text) <= max ? text : [...text].slice(0, max).join("");
}
