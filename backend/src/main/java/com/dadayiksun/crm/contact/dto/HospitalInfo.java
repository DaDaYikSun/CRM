package com.dadayiksun.crm.contact.dto;

/**
 * B-04 병원 정보 (FR-ADM-008, POL-RPT-001, API 설계 3-10 {@code GET · PUT /api/admin/hospital}). 입력 · 출력 모양이 같다.
 *
 * @param name  병원 이름 (setting HOSPITAL_NAME). 문자 {병원 이름}과 리포트에 같이 쓴다
 * @param phone 병원 전화번호 (setting HOSPITAL_PHONE). 숫자만 저장하고 보낼 때 하이픈을 넣는다 (DB 4-8, 정책 4-3)
 */
public record HospitalInfo(String name, String phone) {
}
