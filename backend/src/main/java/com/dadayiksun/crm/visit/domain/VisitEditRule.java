package com.dadayiksun.crm.visit.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;

import com.dadayiksun.crm.auth.domain.Role;

/**
 * 방문 기록을 고칠 수 있는지 (FR-COM-004, POL-DATA-006, POL-ACC-011). 순수 함수.
 * 타임라인의 {@code editable}과 {@code PATCH /api/visits/{id}}가 같은 판단을 쓴다 (API 설계 3-5, NFR-SEC-002).
 *
 * <ul>
 *   <li>본인이 남긴 기록이고, 남긴 날(한국 시간)이 오늘이어야 한다. 방문 날짜가 아니라 기록한 날이다 (DB 설계 4-14 {@code DATE(created_at) = 오늘})</li>
 *   <li>지금 역할이 그 종류의 기록을 쓸 수 있어야 한다: 미용사는 미용 기록만 (POL-ACC-011, API 설계 2장)</li>
 * </ul>
 */
public final class VisitEditRule {

    private VisitEditRule() {
    }

    /** 지금 역할이 이 종류의 방문 기록을 쓸 수 있는가. 미용사는 접종 기록을 못 쓴다 (T3) */
    public static boolean roleMayWrite(Role role, ServiceType serviceType) {
        return role != Role.GROOMER || serviceType == ServiceType.GROOMING;
    }

    /** 본인 · 당일인가 (POL-DATA-006). 역할은 보지 않는다 */
    public static boolean ownSameDay(long createdBy, LocalDateTime createdAt, long staffId, LocalDate today) {
        return createdBy == staffId && createdAt.toLocalDate().equals(today);
    }

    /** 타임라인 [수정]을 보일지 (API 설계 3-5 {@code editable}) */
    public static boolean editable(ServiceType serviceType, long createdBy, LocalDateTime createdAt, long staffId, Role role,
                                   LocalDate today) {
        return roleMayWrite(role, serviceType) && ownSameDay(createdBy, createdAt, staffId, today);
    }
}
