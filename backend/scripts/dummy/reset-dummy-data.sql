-- 시연 데이터만 비우기 (테이블 · 기본 데이터는 그대로). 실행 뒤 local · demo 프로필로 켜면 적재기가 CSV를 다시 넣는다.
-- 남기는 것: 직원(적재기가 login_id로 다시 씀) · 설정 · 품종 · 털 유형 · 접종 종류 · 접종 규칙 · 문구 · 규칙 변경 기록, Flyway 이력
-- 지우는 것: 보호자 · 아이 · 방문 · 예정 일정 · 연락 기록 · 예약(앞날 예약 포함), 그 기록들의 수정 · 상태 · 태그 변경 기록, 로그인 세션
-- 실행 전에 README '시연 전 다시 넣기'의 2 · 3번(DB 확인 · 백업)을 한다.
SET FOREIGN_KEY_CHECKS = 0;
DELETE FROM reservation_vaccine_type;
DELETE FROM reservation;
DELETE FROM contact_log;
DELETE FROM schedule;
DELETE FROM visit;
DELETE FROM pet;
DELETE FROM guardian;
DELETE FROM change_log WHERE target_type IN ('VISIT', 'CONTACT_LOG', 'PET', 'GUARDIAN');
DELETE FROM SPRING_SESSION_ATTRIBUTES;
DELETE FROM SPRING_SESSION;
SET FOREIGN_KEY_CHECKS = 1;
