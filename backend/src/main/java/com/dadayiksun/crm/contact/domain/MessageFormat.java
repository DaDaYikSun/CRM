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

    /** 채운 문자의 최대 글자 수 (DB 4-11 contact_log.sms_body VARCHAR(1000)). 넘으면 모의 발송 INSERT가 실패한다 (#321) */
    public static final int SMS_BODY_MAX = 1000;

    // 칸마다 들어갈 수 있는 가장 긴 값의 글자 수 (#321). 문구를 저장할 때 이 값으로 채워 SMS_BODY_MAX를 넘는지 본다
    /** {병원 이름}: DB 4-8 setting_value VARCHAR(100) (HospitalInfoService.VALUE_MAX) */
    static final int HOSPITAL_NAME_MAX = 100;
    /** {아이 이름}: DB pet.name VARCHAR(30) */
    static final int PET_NAME_MAX = 30;
    /** {접종 종류}: DB vaccine_type.name VARCHAR(50). 미용 문구는 빈 값 */
    static final int VACCINE_TYPE_NAME_MAX = 50;
    /** {병원 전화번호}: DB 4-8 setting_value VARCHAR(100). 하이픈 규칙에 안 맞으면 저장된 숫자 그대로 들어간다 */
    static final int HOSPITAL_PHONE_MAX = 100;
    /** {예정일}: 연도가 붙고 '(지남)'까지 붙은 가장 긴 형식 ('2025년 12월 31일(지남)', 연도 네 자리) */
    static final String LONGEST_DUE_DATE = dueDate(LocalDate.of(9998, 12, 31), LocalDate.of(9999, 1, 1));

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

    /**
     * 문구를 칸마다 가장 긴 값으로 채웠을 때의 글자 수 (#321). 문구 저장 때 {@link #SMS_BODY_MAX}를 넘으면 막는다.
     * 글자 수는 MySQL VARCHAR와 같게 코드 포인트로 센다
     *
     * @param code VACCINE · GROOMING. 미용 문구의 {접종 종류}는 빈 값으로 채워진다
     */
    public static int longestFilledLength(String code, String body) {
        String filled = fill(body, new Values("가".repeat(HOSPITAL_NAME_MAX), "가".repeat(PET_NAME_MAX),
                VACCINE.equals(code) ? "가".repeat(VACCINE_TYPE_NAME_MAX) : null, LONGEST_DUE_DATE,
                "0".repeat(HOSPITAL_PHONE_MAX)));
        return filled.codePointCount(0, filled.length());
    }

    /**
     * 채운 문자를 {@link #SMS_BODY_MAX}자에서 자른다 (#321). 이번 검사 전에 저장된 긴 문구로도 모의 발송 INSERT가 실패해
     * 2일차 연락 저장까지 되돌아가지 않게 한다 (K21). 새로 저장하는 문구는 {@link #longestFilledLength}로 막으므로 잘리지 않는다
     */
    public static String fitSmsBody(String body) {
        if (body.codePointCount(0, body.length()) <= SMS_BODY_MAX) {
            return body;
        }
        return body.substring(0, body.offsetByCodePoints(0, SMS_BODY_MAX));
    }
}
