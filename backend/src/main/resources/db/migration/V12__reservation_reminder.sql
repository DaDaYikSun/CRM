-- #436 예약 전날 안내 문자 (FR-RSV-009, POL-RSV-017). 보낸 시각을 남겨 같은 예약에 두 번 보내지 않는다.
ALTER TABLE reservation
  ADD COLUMN reminder_sent_at DATETIME NULL COMMENT '전날 안내 문자를 보낸 시각, NULL = 안 보냄 [POL-RSV-017]';
