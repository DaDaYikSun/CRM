package com.dadayiksun.crm.contact.repository;

/**
 * 보호자의 전화 응답 횟수 (FR-CUS-011, 정책 2-5 응답 패턴 [제안]). 조회 전용 (K17 ②).
 * 연락 묶음({@code contact_group_id}) 하나를 한 번으로 센다. 문자는 세지 않는다.
 */
public interface ContactResponseQuery {

    /**
     * 묶음 안에 '전화 안 받음'이 아닌 결과가 하나라도 있으면 받음, 아니면 안 받음. 번호 오류뿐인 묶음은 센 연락에서 뺀다.
     * 안 받음 · 번호 오류가 섞인 묶음은 '받음 먼저'로 받음이다 (정책 2-5 6번 [제안, 류다연 결정 2026-12-04], PR #530 리뷰).
     */
    Counts counts(long guardianId);

    record Counts(long called, long answered) {
    }
}
