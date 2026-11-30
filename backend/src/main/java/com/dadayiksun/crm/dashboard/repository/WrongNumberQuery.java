package com.dadayiksun.crm.dashboard.repository;

import java.util.List;

import com.dadayiksun.crm.dashboard.dto.WrongNumberItem;

/**
 * 번호 오류 보호자 모음 (FR-DASH-004, API 설계 3-8, DB 설계 5-4). {@code guardian.phone_status = 'WRONG'}인 보호자.
 * customer 주인 테이블(guardian)을 읽는 조회 전용 쿼리다. 저장된 번호 상태만 읽고 다시 판단하지 않는다 (K17 ②).
 */
public interface WrongNumberQuery {

    long count();

    List<WrongNumberItem> find(int limit, long offset);
}
