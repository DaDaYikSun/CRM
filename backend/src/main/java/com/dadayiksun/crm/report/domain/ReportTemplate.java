package com.dadayiksun.crm.report.domain;

/**
 * 리포트 양식 한 행 (DB 설계 4-13 {@code report_template}, POL-RPT-001, FR-ADM-009). 진료 내용 칸은 일부러 없다 (POL-RPT-002).
 * 기본값(제목 · 최근 1년 · 아래 안내)은 V1 컬럼 기본값(T5)이고 코드에 두지 않는다.
 *
 * @param title         '{아이 이름}'이 들어 있는 제목
 * @param historyMonths 지난 이력 기간(개월). null이면 전체
 * @param footerText    아래 안내 문구. null이면 없음
 */
public record ReportTemplate(String title, boolean showPetInfo, boolean showNextDue, boolean showHistory,
        boolean showGuidance, Integer historyMonths, String footerText) {

    /** 제목 안의 칸 이름 (POL-RPT-001, API 설계 3-9 '서버가 채운다') */
    public static final String PET_NAME_PLACEHOLDER = "{아이 이름}";

    public String titleFor(String petName) {
        return title.replace(PET_NAME_PLACEHOLDER, petName);
    }
}
