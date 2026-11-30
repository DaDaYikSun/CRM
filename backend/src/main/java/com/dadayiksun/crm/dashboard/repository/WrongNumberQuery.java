package com.dadayiksun.crm.dashboard.repository;

import java.time.LocalDate;
import java.util.List;

/**
 * S-02 ④ 번호 오류 보호자 모음 조회 (FR-DASH-004, C22, DB 설계 5-4). 다른 도메인 테이블을 읽기만 한다 (K17 ②):
 * guardian · pet(customer), contact_log(contact), staff(auth).
 */
public interface WrongNumberQuery {

    /** {@code guardian.phone_status = 'WRONG'}인 보호자 수 */
    long count();

    /** 번호 오류로 남긴 날이 최근인 순 (같으면 보호자 ID 순) */
    List<Row> page(int limit, long offset);

    /**
     * @param petNames      무지개다리가 아닌 아이 이름, 등록 순
     * @param wrongMarkedOn 마지막 '번호 오류' 연락을 남긴 날. 연락 기록이 없으면 null
     * @param wrongMarkedBy 그 연락을 남긴 직원 이름
     */
    record Row(long guardianId, String name, String phoneLast4, LocalDate phoneCheckedAt, List<String> petNames,
               LocalDate wrongMarkedOn, String wrongMarkedBy) {
    }
}
