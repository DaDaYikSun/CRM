package com.dadayiksun.crm.admin.dto;

/** B-03 기준값 (FR-ADM-004): 누락 기준 일수 · 연락 보류 기간 일수 */
public record AdminSettings(Integer missThresholdDays, Integer rainbowHoldDays) {
}
