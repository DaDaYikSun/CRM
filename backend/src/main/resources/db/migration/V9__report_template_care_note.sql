-- #413 리포트에 병원 공통 진료 · 상담 · 홈케어 안내 (B-05에서 관리자가 적는 문구 하나, 아이마다 다르지 않음).
-- 비면 리포트에 그 칸을 그리지 않는다. 길이는 footer_text(300)보다 넉넉히 500자.
ALTER TABLE report_template
  ADD COLUMN care_note VARCHAR(500) NULL COMMENT '진료 · 상담 · 홈케어 안내 (병원 공통, #413)' AFTER footer_text;
