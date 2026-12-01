-- V7__clear_groom_interval_without_groom.sql: 미용 기록이 없는 아이의 개인 미용 주기를 비운다 (#363, 정책 7-3, POL-CYC-002, #328 · #338)
-- 예전에는 미용 기록 0회인 아이에게도 털 유형 기본 간격을 저장해 S-07 · S-10 · S-11에 '개인 미용 주기'가 보였다.
-- 앞으로는 cycle이 0회면 비워 저장한다. 이미 저장된 값은 여기서 한 번 비운다 (켤 때 다시 계산은 활성 아이만 돌아 무지개다리 아이가 남으므로).
-- 첫 미용을 기록하면 cycle이 다시 채운다. 머지된 마이그레이션은 고치지 않는다 (CLAUDE.md 5번).

UPDATE pet p
   SET p.groom_interval_days = NULL,
       p.groom_interval_basis = NULL
 WHERE p.groom_interval_days IS NOT NULL
   AND NOT EXISTS (SELECT 1 FROM visit v WHERE v.pet_id = p.pet_id AND v.service_type = 'GROOMING');
