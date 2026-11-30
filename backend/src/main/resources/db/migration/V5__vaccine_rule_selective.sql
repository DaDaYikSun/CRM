-- V5__vaccine_rule_selective.sql: 선택 접종 3종(코로나 장염 · 켄넬코프 · 인플루엔자) 규칙 6행 (#207 2단계, 접종 규칙 표 3장, DB 설계 4-7)
-- V2 4장에서 미확정이라 뺀 행 중 남은 것을 채운다. 종합백신 2행 · 광견병 112일은 V4(#207 1단계)가 넣었다.
-- 접종 규칙 표 2장 3 · 4번 확정 (2026-11-27 양다연, #194): 국내 6차 접종표대로 기초 2회, 간격 14일, 그 뒤 매년.
-- 선택 접종은 그 종류의 접종 기록이 있는 아이만 예정한다 (2장 8번). 그 계산(#204)이 머지된 뒤라 이제 넣는다.
-- 머지된 V2 · V4는 고치지 않는다. 값을 바꾸거나 더하면 번호를 올린 새 파일로 (CLAUDE.md 5번).

-- 코로나 장염: 생후 6주부터 2주 간격 2회 (6차 접종표 1 · 2차), 그 뒤 매년
INSERT INTO vaccine_rule (vaccine_type_id, phase, age_from_days, age_to_days, interval_days, dose_count, note)
SELECT vaccine_type_id, 'PRIMARY', 42, 365, 14, 2,
       '생후 6주부터 2주(14일) 간격 2회. 국내 6차 접종표 1 · 2차 (접종 규칙 표 1-1 · 2장 3번)'
  FROM vaccine_type WHERE code = 'CORONA';
INSERT INTO vaccine_rule (vaccine_type_id, phase, age_from_days, age_to_days, interval_days, dose_count, note)
SELECT vaccine_type_id, 'BOOSTER', 365, NULL, 365, NULL, '매년 1회 (접종 규칙 표 1장 · 2장 3번)'
  FROM vaccine_type WHERE code = 'CORONA';

-- 켄넬코프: 생후 10주부터 2주 간격 2회 (6차 접종표 3 · 4차), 그 뒤 매년
INSERT INTO vaccine_rule (vaccine_type_id, phase, age_from_days, age_to_days, interval_days, dose_count, note)
SELECT vaccine_type_id, 'PRIMARY', 70, 365, 14, 2,
       '생후 10주부터 2주(14일) 간격 2회. 국내 6차 접종표 3 · 4차 (접종 규칙 표 1-1 · 2장 3번)'
  FROM vaccine_type WHERE code = 'KENNEL';
INSERT INTO vaccine_rule (vaccine_type_id, phase, age_from_days, age_to_days, interval_days, dose_count, note)
SELECT vaccine_type_id, 'BOOSTER', 365, NULL, 365, NULL, '매년 1회 (접종 규칙 표 1장 · 2장 3번)'
  FROM vaccine_type WHERE code = 'KENNEL';

-- 인플루엔자: 생후 14주부터 2주 간격 2회 (6차 접종표 5 · 6차), 그 뒤 매년
INSERT INTO vaccine_rule (vaccine_type_id, phase, age_from_days, age_to_days, interval_days, dose_count, note)
SELECT vaccine_type_id, 'PRIMARY', 98, 365, 14, 2,
       '생후 14주부터 2주(14일) 간격 2회. 국내 6차 접종표 5 · 6차 (접종 규칙 표 1-1 · 2장 3번)'
  FROM vaccine_type WHERE code = 'INFLUENZA';
INSERT INTO vaccine_rule (vaccine_type_id, phase, age_from_days, age_to_days, interval_days, dose_count, note)
SELECT vaccine_type_id, 'BOOSTER', 365, NULL, 365, NULL, '매년 1회 (접종 규칙 표 1장 · 2장 3번)'
  FROM vaccine_type WHERE code = 'INFLUENZA';
