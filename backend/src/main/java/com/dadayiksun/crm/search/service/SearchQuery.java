package com.dadayiksun.crm.search.service;

/**
 * 검색어 정리 (FR-SRCH-001, API 설계 3-4). 띄어쓰기 · 하이픈을 지우고, 숫자만 남으면 전화번호, 아니면 이름 앞부분.
 * 초성 자음(ㄱ-ㅎ)만 있으면 초성 칸 앞부분으로 찾는다 (FR-SRCH-003).
 * 초성과 글자가 섞이면 이름 앞부분으로 찾는다 (임시 결정, #172 본문에 기준 없음).
 * 이름(또는 초성) 뒤에 숫자 4자리가 붙으면('김민수 1234') 이름 앞부분과 번호 뒤 4자리를 함께 맞춘다:
 * 정책 4-2 '검색 결과 많음'이 "번호 뒤 4자리를 함께 넣으면 더 빨리 찾을 수 있습니다"라고 안내해서다 (PR #481 CodeRabbit 리뷰).
 */
public record SearchQuery(String text, boolean phone, boolean chosung) {

    /** 이름 칸 길이(30)보다 긴 검색어는 의미가 없어 자른다 */
    private static final int MAX_LENGTH = 30;

    public static SearchQuery parse(String raw) {
        String text = raw == null ? "" : raw.replaceAll("[\\s-]", "");
        if (text.length() > MAX_LENGTH) {
            text = text.substring(0, MAX_LENGTH);
        }
        return new SearchQuery(text, text.matches("\\d+"), text.matches("[ㄱ-ㅎ]+"));
    }

    public boolean isEmpty() {
        return text.isEmpty();
    }

    /** 이름 뒤에 번호 뒤 4자리가 붙었는가 ('김민수1234'). 숫자만이면 전화번호라 아니다 */
    public boolean nameWithLast4() {
        return !phone && text.matches(".*\\D\\d{4}");
    }

    /** nameWithLast4일 때 이름 부분 */
    public String namePart() {
        return nameWithLast4() ? text.substring(0, text.length() - 4) : text;
    }

    /** nameWithLast4일 때 번호 뒤 4자리 */
    public String last4() {
        return nameWithLast4() ? text.substring(text.length() - 4) : null;
    }
}
