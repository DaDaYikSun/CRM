-- V6__vaccine_rule_complete_from_age.sql: 종합백신은 생후 16주 이후 기록 1건이면 기초접종 끝 (#266, 접종 규칙 표 2장 7번 · 3장, DB 설계 4-7)
-- 횟수 행(dose_count)에 '이 나이(일) 이후에 맞은 기록이 있으면 이 행 횟수를 다 채운 것으로 본다'를 담는 칸을 더한다.
-- 종류 이름 · 112일을 계산 코드에 박지 않으려고 규칙 행 값으로 둔다 (CLAUDE.md 3번). NULL이면 예외 없음(지금 규칙 그대로).
-- 지금은 종합백신 PRIMARY 행만 채운다. 선택 접종 3종은 따로 정한다 (#229 3번). 관리자 화면(#175)에서 고치는 값이 아니다.
-- 머지된 마이그레이션은 고치지 않는다. 값을 바꾸거나 더하면 번호를 올린 새 파일로 (CLAUDE.md 5번).

ALTER TABLE vaccine_rule
  ADD COLUMN complete_from_age_days INT NULL
    COMMENT '이 나이(일) 이후 접종 기록이 1건이라도 있으면 이 행 횟수를 다 채운 것으로 봄, NULL = 예외 없음 (횟수 행만)' AFTER dose_count,
  ADD CONSTRAINT ck_vaccine_rule_complete_from CHECK (complete_from_age_days IS NULL OR (dose_count IS NOT NULL AND complete_from_age_days >= 0));

UPDATE vaccine_rule r JOIN vaccine_type t ON t.vaccine_type_id = r.vaccine_type_id
   SET r.complete_from_age_days = 112,
       -- 관리자 화면(#175)은 이 칸을 보이지 않고 근거 메모만 보여 준다. 메모에 예외를 적어 '5회'만 보고 헷갈리지 않게 (PR #284 리뷰)
       r.note = '생후 6주부터 2주(14일) 간격 5회. 생후 16주(112일) 이후 1회 맞았으면 기초 끝 → 매년 (접종 규칙 표 1-1 · 2장 4 · 7번)'
 WHERE t.code = 'DHPPL' AND r.phase = 'PRIMARY'
   AND r.dose_count IS NOT NULL; -- CHECK에 걸려 V6이 반만 적용되지 않게 (ALTER는 되돌릴 수 없다, PR #284 리뷰)
