-- V8__visit_unique_same_day.sql: 같은 아이 · 같은 날 · 같은 서비스(접종이면 같은 종류) 방문을 DB에서도 막는다 (#331, 팀 결정 K25)
-- 앱은 #148 결정대로 pet 행 FOR UPDATE + existsSameDay로 400을 낸다 (PR #220). 이 키는 그 검사를 지나친 경우의 마지막 방어다.
-- 미용은 vaccine_type_id가 NULL이라 일반 UNIQUE는 NULL끼리 다르게 봐 막지 못한다. 그래서 IFNULL(vaccine_type_id, 0) 함수 키 부분을 쓴다 (MySQL 8.0.13+).
-- 방문 날짜 · 종류는 수정할 수 없고(POL-DATA-007, 메모 · 데려온 사람만 고침) 지우는 API도 없어 기존 흐름은 바뀌지 않는다.
-- 더미 CSV(#359)에는 같은 날 중복이 없다 (vaccinations · groomings 확인). 머지된 마이그레이션은 고치지 않는다 (CLAUDE.md 5번).

ALTER TABLE visit
  ADD UNIQUE KEY uk_visit_same_day (pet_id, service_type, (IFNULL(vaccine_type_id, 0)), visit_date);
