package com.dadayiksun.crm.dashboard.dto;

import java.time.LocalDate;
import java.util.List;

/** S-02 고객 그룹 · 누락 위험 아이 (FR-DASH-006, API 설계 3-8) */
public record CustomerGroupsResponse(Groups groups, AtRisk atRisk) {

    /** 그룹별 보호자 수 */
    public record Groups(long loyal, long regular, long dormant) {
    }

    /** total = 전체 아이 수, items = 가장 오래 지난 순 앞쪽 일부 */
    public record AtRisk(long total, List<Item> items) {
    }

    public record Item(long petId, String petName, String guardianName, LocalDate dueDate) {
    }
}
