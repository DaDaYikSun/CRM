package com.dadayiksun.crm.dashboard.repository;

import java.time.LocalDate;
import java.util.List;

/**
 * S-02 고객 그룹 · 누락 위험 아이 조회 (FR-DASH-006, 정책 2-9, DB 설계 5-4). 다른 도메인 테이블을 읽기만 한다 (K17 ②):
 * guardian · pet(customer), visit(visit), schedule(cycle). 판단(누락 등)은 다시 계산하지 않고 저장된 {@code missed_at}을 본다.
 * 무지개다리 아이는 방문도 세지 않고 위험 목록에도 올리지 않는다 (POL-END-002).
 */
public interface CustomerGroupQuery {

    /** 그룹별 보호자 수. 활성 아이가 하나라도 있는 보호자만 센다 */
    Groups groups(LocalDate loyalRecentFrom, LocalDate windowFrom, int loyalMinVisits);

    record Groups(long loyal, long regular, long dormant) {
    }

    /** 누락 이력이 있고 지금 열린 주기의 예정일이 지났지만 누락 판정 전인 아이 수 */
    long atRiskCount(LocalDate today);

    /** 가장 오래 지난 순. 한 아이는 한 줄(예정일은 지난 열린 주기 중 가장 이른 것) */
    List<AtRisk> atRisk(LocalDate today, int limit);

    record AtRisk(long petId, String petName, String guardianName, LocalDate dueDate) {
    }
}
