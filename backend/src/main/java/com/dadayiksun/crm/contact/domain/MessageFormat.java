package com.dadayiksun.crm.contact.domain;

import java.time.LocalDate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 문자 문구 칸 채우기 규칙 (계약 C18, 정책 4-3, POL-CNT-005, #227). 순수 함수.
 * 프론트 B-04 미리보기(messageTemplateForm.ts)와 같은 규칙이다.
 *
 * <ul>
 *   <li>{예정일}: '11월 20일'. 올해가 아니면 '2027년 1월 5일'. 요일은 넣지 않는다. 예정일이 오늘보다 앞이면 뒤에 '(지남)'</li>
 *   <li>{병원 전화번호}: 숫자만 저장한 값을 하이픈 형식으로. 규칙에 안 맞으면 저장된 그대로</li>
 *   <li>{아이 이름}과 {예정일}이 빠진 문구는 저장하지 않는다 (POL-CNT-005)</li>
 * </ul>
 */
public final class MessageFormat {

    public static final String HOSPITAL_NAME = "{병원 이름}";
    public static final String PET_NAME = "{아이 이름}";
    public static final String VACCINE_TYPE = "{접종 종류}";
    public static final String DUE_DATE = "{예정일}";
    public static final String HOSPITAL_PHONE = "{병원 전화번호}";

    /** 문구 종류 (DB 4-12 template_code) */
    public static final String VACCINE = "VACCINE";
    public static final String GROOMING = "GROOMING";

    // 02는 02-000-0000 · 02-0000-0000, 그 밖의 지역번호 · 010은 031-000-0000 · 010-0000-0000, 8자리 대표번호는 1588-0000 (정책 4-3)
    private static final Pattern SEOUL = Pattern.compile("^(02)(\\d{3,4})(\\d{4})$");
    private static final Pattern AREA_OR_MOBILE = Pattern.compile("^(0\\d{2})(\\d{3,4})(\\d{4})$");
    private static final Pattern REPRESENTATIVE = Pattern.compile("^(\\d{4})(\\d{4})$");

    private MessageFormat() {
    }

    /** 문구 종류가 접종 안내 · 미용 안내 중 하나인지 */
    public static boolean isTemplateCode(String code) {
        return VACCINE.equals(code) || GROOMING.equals(code);
    }

    /** {아이 이름}과 {예정일}이 모두 들어 있는지 (POL-CNT-005, DB 4-12 CHECK) */
    public static boolean hasRequiredPlaceholders(String body) {
        return body != null && body.contains(PET_NAME) && body.contains(DUE_DATE);
    }

    /** {예정일} 자리에 넣는 값 (정책 4-3 {예정일} 형식 · 예정일이 지난 주기, #227) */
    public static String dueDate(LocalDate due, LocalDate today) {
        String date = due.getYear() == today.getYear()
                ? due.getMonthValue() + "월 " + due.getDayOfMonth() + "일"
                : due.getYear() + "년 " + due.getMonthValue() + "월 " + due.getDayOfMonth() + "일";
        return due.isBefore(today) ? date + "(지남)" : date;
    }

    /** {병원 전화번호} 자리에 넣는 값 (정책 4-3 {병원 전화번호} 형식, POL-RPT-001과 같음) */
    public static String hospitalPhone(String stored) {
        for (Pattern pattern : new Pattern[] {SEOUL, AREA_OR_MOBILE, REPRESENTATIVE}) {
            Matcher m = pattern.matcher(stored);
            if (m.matches()) {
                StringBuilder out = new StringBuilder(m.group(1));
                for (int i = 2; i <= m.groupCount(); i++) {
                    out.append('-').append(m.group(i));
                }
                return out.toString();
            }
        }
        return stored;
    }

    /** 칸에 넣을 값. 이미 형식을 맞춘 값이다 (예정일 · 전화번호). vaccineTypeName은 미용이면 null */
    public record Values(String hospitalName, String petName, String vaccineTypeName, String dueDate,
                         String hospitalPhone) {
    }

    /** 문구의 칸을 값으로 채운다. 값 안의 글자가 다른 칸으로 다시 바뀌지 않게 한 번에 바꾼다 */
    public static String fill(String body, Values v) {
        String[][] pairs = {
            {HOSPITAL_NAME, v.hospitalName()},
            {PET_NAME, v.petName()},
            {VACCINE_TYPE, v.vaccineTypeName() == null ? "" : v.vaccineTypeName()},
            {DUE_DATE, v.dueDate()},
            {HOSPITAL_PHONE, v.hospitalPhone()},
        };
        StringBuilder out = new StringBuilder();
        int i = 0;
        outer:
        while (i < body.length()) {
            for (String[] pair : pairs) {
                if (body.startsWith(pair[0], i)) {
                    out.append(pair[1]);
                    i += pair[0].length();
                    continue outer;
                }
            }
            out.append(body.charAt(i));
            i++;
        }
        return out.toString();
    }
}
