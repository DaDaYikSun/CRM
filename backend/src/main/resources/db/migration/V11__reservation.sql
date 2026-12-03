-- #430 예약 (팀 결정 K26, DB 설계 4-15 · 4-16 · 4-8, PR #455). V9(#420) · V10(#447) 뒤에 머지한다 (Flyway 순서).
-- 예약 한 건 = 아이 × 서비스 × 시각. 지우지 않고 status로 남긴다 (POL-RSV-009). 겹침은 저장할 때 앱이 그 날짜 BOOKED 행을 잠가 센다.

CREATE TABLE reservation (
  reservation_id     BIGINT        NOT NULL AUTO_INCREMENT,
  pet_id             BIGINT        NOT NULL,
  guardian_id        BIGINT        NOT NULL COMMENT '만들 때 아이의 보호자 복사 [POL-RSV-017 · 018 · 022]',
  service_type       ENUM('VACCINE','GROOMING') NOT NULL,
  reserved_on        DATE          NOT NULL COMMENT '예약 날짜 (한국 날짜) [POL-RSV-004 · 021]',
  start_time         TIME          NOT NULL COMMENT '30분 칸 시작 [POL-RSV-005]',
  end_time           TIME          NOT NULL COMMENT '만들 때 걸리는 시간으로 계산해 저장, 설정을 바꿔도 그대로 [POL-RSV-006]',
  groomer_staff_id   BIGINT        NULL COMMENT '담당 미용사, NULL = 미정 · 접종 [POL-RSV-008]',
  status             ENUM('BOOKED','VISITED','CANCELED','CANCELED_SAME_DAY','NO_SHOW') NOT NULL DEFAULT 'BOOKED'
                                   COMMENT '예약됨 / 방문함 / 취소 / 당일 취소 / 노쇼 [POL-RSV-009]',
  memo               VARCHAR(200)  NULL COMMENT '예약 메모 [POL-RSV-003]',
  contact_log_id     BIGINT        NULL COMMENT '예약함 연락에서 잡았으면 그 연락 행 [POL-RSV-011 · 013]',
  visit_id           BIGINT        NULL COMMENT '방문함으로 끝낸 방문 [POL-RSV-012 · 016]',
  canceled_at        DATETIME      NULL,
  canceled_by        BIGINT        NULL,
  no_show_marked_at  DATETIME      NULL COMMENT '데스크가 노쇼로 표시한 시각 [POL-RSV-010]',
  no_show_marked_by  BIGINT        NULL,
  created_by         BIGINT        NOT NULL,
  created_at         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_by         BIGINT        NULL,
  updated_at         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (reservation_id),
  UNIQUE KEY uk_reservation_visit (visit_id),
  KEY idx_reservation_day (reserved_on, start_time),
  KEY idx_reservation_groomer (groomer_staff_id, reserved_on),
  KEY idx_reservation_pet (pet_id, service_type, reserved_on),
  KEY idx_reservation_guardian (guardian_id, status),
  KEY idx_reservation_status (status, reserved_on),
  CONSTRAINT ck_reservation_groomer CHECK (service_type = 'GROOMING' OR groomer_staff_id IS NULL),
  CONSTRAINT ck_reservation_time    CHECK (end_time > start_time AND MINUTE(start_time) IN (0, 30) AND SECOND(start_time) = 0),
  CONSTRAINT fk_reservation_pet        FOREIGN KEY (pet_id)            REFERENCES pet (pet_id) ON DELETE RESTRICT,
  CONSTRAINT fk_reservation_guardian   FOREIGN KEY (guardian_id)       REFERENCES guardian (guardian_id) ON DELETE RESTRICT,
  CONSTRAINT fk_reservation_groomer    FOREIGN KEY (groomer_staff_id)  REFERENCES staff (staff_id) ON DELETE RESTRICT,
  CONSTRAINT fk_reservation_contact    FOREIGN KEY (contact_log_id)    REFERENCES contact_log (contact_log_id) ON DELETE RESTRICT,
  CONSTRAINT fk_reservation_visit      FOREIGN KEY (visit_id)          REFERENCES visit (visit_id) ON DELETE RESTRICT,
  CONSTRAINT fk_reservation_canceled_by FOREIGN KEY (canceled_by)      REFERENCES staff (staff_id) ON DELETE RESTRICT,
  CONSTRAINT fk_reservation_no_show_by FOREIGN KEY (no_show_marked_by) REFERENCES staff (staff_id) ON DELETE RESTRICT,
  CONSTRAINT fk_reservation_created_by FOREIGN KEY (created_by)        REFERENCES staff (staff_id) ON DELETE RESTRICT,
  CONSTRAINT fk_reservation_updated_by FOREIGN KEY (updated_by)        REFERENCES staff (staff_id) ON DELETE RESTRICT
) ENGINE=InnoDB COMMENT='예약 [K26, FR-RSV-001~006]';

CREATE TABLE reservation_vaccine_type (
  reservation_id   BIGINT  NOT NULL,
  vaccine_type_id  BIGINT  NOT NULL,
  PRIMARY KEY (reservation_id, vaccine_type_id),
  CONSTRAINT fk_rvt_reservation  FOREIGN KEY (reservation_id)  REFERENCES reservation (reservation_id) ON DELETE RESTRICT,
  CONSTRAINT fk_rvt_vaccine_type FOREIGN KEY (vaccine_type_id) REFERENCES vaccine_type (vaccine_type_id) ON DELETE RESTRICT
) ENGINE=InnoDB COMMENT='예약한 접종 종류 [POL-RSV-014]';

-- 예약 설정값 (POL-RSV-004 · 006 · 007, 정책 6장 기본값). reservation 도메인이 쓴다 (K17)
INSERT INTO setting (setting_key, setting_value, value_type, description) VALUES
  ('RESERVATION_OPEN_TIME',            '10:00', 'STRING', '예약 영업 시작 (HH:mm)'),
  ('RESERVATION_CLOSE_TIME',           '19:00', 'STRING', '예약 영업 끝 (HH:mm)'),
  ('RESERVATION_CLOSED_WEEKDAYS',      'SUN',   'STRING', '쉬는 요일 (MON~SUN, 쉼표로 여러 개)'),
  ('RESERVATION_VACCINE_MINUTES',      '30',    'INT',    '접종 예약 걸리는 시간(분)'),
  ('RESERVATION_GROOM_MINUTES_SHORT',  '60',    'INT',    '미용 예약 걸리는 시간(분): 단모'),
  ('RESERVATION_GROOM_MINUTES_MEDIUM', '60',    'INT',    '미용 예약 걸리는 시간(분): 중모'),
  ('RESERVATION_GROOM_MINUTES_LONG',   '120',   'INT',    '미용 예약 걸리는 시간(분): 장모'),
  ('RESERVATION_GROOM_MINUTES_CURLY',  '120',   'INT',    '미용 예약 걸리는 시간(분): 곱슬'),
  ('RESERVATION_VACCINE_PER_SLOT',     '2',     'INT',    '접종 한 칸(30분)에 받는 아이 수');
