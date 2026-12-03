package com.dadayiksun.crm.contact.repository;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** contact_log 쓰기. contact는 이 테이블에만 쓴다 (K17 ①). */
public interface ContactLogRepository {

    /** 새 contact_log_id (예약의 contact_log_id에 씀, #434) */
    long insert(Row row);

    /** 2일차 안내 문자 모의 발송 기록 한 행 (POL-TGT-006, POL-CNT-005). 연락 결과와 같은 트랜잭션 (K21) */
    void insertMockSms(MockSmsRow row);

    /** 재방문 전환 표시 (FR-CNT-004, DB 설계 5-3): 그 연락 행만 is_converted = 1, converted_visit_id */
    void markConverted(long contactLogId, long visitId);

    /** 그 주기의 전환 표시를 모두 지운다. 완료 방문이 바뀌면(T16 늦은 입력, #270) 전환을 다시 정하기 전에 부른다 */
    void clearConverted(long scheduleId);

    /** result는 없고 method = SMS. 보낸 문구 원문을 남긴다 (DB 설계 4-11 sms_body) */
    record MockSmsRow(String groupId, long guardianId, long petId, long scheduleId, String template, String body,
                      LocalDateTime contactedAt, long createdBy) {
    }

    /** 예정 항목 하나의 연락 결과 한 행. 같은 저장의 행들은 같은 {@code groupId} */
    record Row(String groupId, long guardianId, long petId, long scheduleId, String method, String result,
               String talkedWith, String memo, LocalDate nextContactDate, LocalDateTime contactedAt, long createdBy) {
    }
}
