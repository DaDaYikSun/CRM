-- #414 동물 종류 강아지 · 고양이 · 기타 (NFR-EXT-002 · POL-REG-003, v2 앞당김).
-- 고양이 · 기타는 접종 예정을 만들지 않는다 (접종 규칙 표는 강아지 기준, cycle이 species로 거른다).
-- 기타는 동물 이름만 직접 받는다 (species_other, 20자). 품종은 종류별 선택지 (breed.species).
ALTER TABLE pet
  MODIFY COLUMN species ENUM('DOG','CAT','OTHER') NOT NULL DEFAULT 'DOG' COMMENT '동물 종류 [NFR-EXT-002, #414]',
  ADD COLUMN species_other VARCHAR(20) NULL COMMENT '기타일 때 동물 이름 (토끼 등), 기타가 아니면 NULL [#414]' AFTER species;

ALTER TABLE breed
  MODIFY COLUMN species ENUM('DOG','CAT','OTHER') NOT NULL DEFAULT 'DOG' COMMENT '동물 종류 [POL-REG-003, #414]';

-- 고양이 기본 품종과 종류마다 '기타'. 목록은 관리자가 B-03에서 더하고 숨긴다 (설정값, POL-REG-002)
INSERT INTO breed (species, name, default_coat_type_id, sort_order)
SELECT v.species, v.name, c.coat_type_id, v.sort_order
  FROM (SELECT 'CAT' AS species, '코리안 쇼트헤어' AS name, 'SHORT' AS coat, 1 AS sort_order
        UNION ALL SELECT 'CAT', '러시안 블루', 'SHORT', 2
        UNION ALL SELECT 'CAT', '브리티시 쇼트헤어', 'SHORT', 3
        UNION ALL SELECT 'CAT', '스코티시 폴드', 'SHORT', 4
        UNION ALL SELECT 'CAT', '페르시안', 'LONG', 5
        UNION ALL SELECT 'CAT', '기타', NULL, 99
        UNION ALL SELECT 'OTHER', '기타', NULL, 99) v
  -- 숨긴 털 유형은 기본값으로 잇지 않는다: 등록 화면이 미리 고른 값이 선택지에 없어 저장이 막힌다 (POL-REG-002, PR #447 리뷰)
  LEFT JOIN coat_type c ON c.code = v.coat AND c.is_active = 1;
