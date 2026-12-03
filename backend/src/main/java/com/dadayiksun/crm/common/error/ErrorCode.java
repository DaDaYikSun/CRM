package com.dadayiksun.crm.common.error;

import org.springframework.http.HttpStatus;

/**
 * 오류 코드와 문구 (API 설계 1-5). 문구는 정책 정의서 4-2 그대로다. 바꾸지 않는다 (CLAUDE.md 3번).
 * VALIDATION_FAILED의 문구는 칸마다 다르다 (필수 칸: "{항목}을(를) 입력해 주세요.").
 * INTERNAL_ERROR는 요청 종류(조회 · 저장)로 문구를 고른다 ({@link #internalErrorMessage(boolean)}).
 */
public enum ErrorCode {

    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, null),
    PASSWORD_RULE(HttpStatus.BAD_REQUEST, "비밀번호는 8자 이상, 영문과 숫자를 섞어 주세요."),
    RULE_VALUE_INVALID(HttpStatus.BAD_REQUEST, "값이 비었거나 0 이하라 저장하지 못했습니다. 1 이상의 숫자를 입력해 주세요."),
    RULE_AGE_RANGE_INVALID(HttpStatus.BAD_REQUEST, "끝 나이가 시작 나이보다 커야 저장할 수 있습니다. 끝 나이를 다시 입력해 주세요."),
    TEMPLATE_PLACEHOLDER_MISSING(HttpStatus.BAD_REQUEST, "필수 칸이 빠져 저장하지 못했습니다. 문구에 '{아이 이름}'과 '{예정일}'을 넣어 주세요."),
    REPORT_SECTION_REQUIRED(HttpStatus.BAD_REQUEST, "고른 항목이 없어 저장하지 못했습니다. 리포트에 담을 항목을 하나 이상 골라 주세요."),
    LOGIN_FAILED(HttpStatus.UNAUTHORIZED, "아이디 또는 비밀번호가 맞지 않습니다."),
    SESSION_EXPIRED(HttpStatus.UNAUTHORIZED, "다시 로그인해 주세요."),
    FORBIDDEN(HttpStatus.FORBIDDEN, "이 작업을 할 권한이 없습니다. 필요하면 관리자에게 문의해 주세요."),
    PASSWORD_CHANGE_REQUIRED(HttpStatus.FORBIDDEN, "임시 비밀번호로 로그인했습니다. 새 비밀번호를 정해 주세요."),
    /** 정책 4-2 '고칠 수 없는 기록'. 앞 문장(안 된 내용)은 정책 #103에서 더해졌다 (#178에서 맞춤) */
    EDIT_NOT_ALLOWED(HttpStatus.FORBIDDEN, "이 기록은 고칠 수 없습니다. 본인이 남긴 기록만, 남긴 날에만 고칠 수 있습니다."),
    NOT_FOUND(HttpStatus.NOT_FOUND, "찾는 정보가 없습니다. 목록에서 다시 찾아 주세요."),
    SMS_NOT_AGREED(HttpStatus.CONFLICT, "안내 문자 수신에 동의하지 않은 보호자입니다. 전화로 연락해 주세요."),
    PET_RAINBOW(HttpStatus.CONFLICT, "무지개다리로 표시된 아이라 기록을 남길 수 없습니다. 기록이 필요하면 관리자에게 표시 되돌리기를 요청해 주세요."),
    /** 무지개다리 아이는 일정 요약 리포트를 만들지 않는다 (POL-END-002, 정책 4-2, #277). 상태는 PET_RAINBOW와 같은 409 */
    PET_RAINBOW_REPORT(HttpStatus.CONFLICT, "무지개다리로 표시된 아이라 일정 요약 리포트를 만들지 않습니다. 지난 기록은 아이 상세에서 볼 수 있습니다."),
    LOGIN_ID_TAKEN(HttpStatus.CONFLICT, "이미 쓰는 아이디입니다. 다른 아이디를 입력해 주세요."),
    /** 같은 이름의 품종 · 털 유형 선택지 (정책 4-2 '같은 선택지 (B-03)', FR-ADM-005, #182) */
    OPTION_DUPLICATE(HttpStatus.CONFLICT, "이미 있는 선택지입니다. 다른 이름을 입력해 주세요."),
    // 예약 오류 (API 설계 1-5, K26, #431). 문구는 정책 4-2 (#493, #507)
    /** 영업시간 밖 · 쉬는 요일 · 지난 시간 · 2개월 넘음 · 30분 칸 시작이 아님 (POL-RSV-004 · 005 · 021) */
    RESERVATION_OUT_OF_HOURS(HttpStatus.BAD_REQUEST, "예약할 수 없는 시간이라 저장하지 못했습니다. 영업시간 안에서, 지금보다 뒤이고 2개월 안인 시간을 30분 칸의 시작 시각(예: 10:00, 10:30)으로 골라 주세요."),
    /** 같은 미용사의 미용 예약과 겹침, 접종 칸이 다 참, 같은 아이 · 같은 서비스 예약과 시간이 겹침, 잠금 시간 초과 (POL-RSV-007 · 008). #431 완료 조건대로 400 */
    RESERVATION_CONFLICT(HttpStatus.BAD_REQUEST, "이 시간에는 저장하지 못했습니다. 예약이 이미 찼거나 다른 사람이 같은 칸을 처리 중일 수 있으니, 잠시 뒤 다시 시도하거나 다른 시간이나 담당 미용사를 골라 주세요."),
    /** '예약됨'이 아닌 예약을 고치기 · 취소 · 노쇼 표시 (POL-RSV-009 · 010) */
    RESERVATION_NOT_BOOKED(HttpStatus.CONFLICT, "이미 취소 · 노쇼 · 방문함으로 바뀐 예약이라 바꿀 수 없습니다. 예약표를 새로 고쳐 확인해 주세요."),
    /**
     * 같은 저장 키에 다른 본문 (#475, K15). 처음 저장은 이미 끝났다: 화면은 새로 불러와 저장된 내용을 보이고 이 문구를 알린다.
     * 문구는 정책 4-2 '같은 저장을 고쳐 다시 보냄' (#493, #507)
     */
    IDEMPOTENCY_BODY_CHANGED(HttpStatus.CONFLICT, "이미 저장된 내용이 있어 화면을 새로 불러왔습니다. 고칠 것이 있으면 저장된 기록에서 고쳐 주세요."),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, null);

    /**
     * [?] 형식 틀림 · 정해진 값 밖 · page 오류처럼 칸 이름으로 문구를 만들 수 없는 VALIDATION_FAILED의 임시 문구.
     * 정책 4-2에 공통 문구가 없다 (API 설계 7장 18번, 정책 담당). 정해지면 이 값만 바꾼다.
     */
    public static final String VALIDATION_FALLBACK_MESSAGE = "입력한 값을 확인해 주세요.";

    /** 정책 4-2 '필수 항목'. {항목}에 칸 이름을 넣는다. */
    public static final String REQUIRED_TEMPLATE = "%s을(를) 입력해 주세요.";

    private final HttpStatus status;
    private final String message;

    ErrorCode(HttpStatus status, String message) {
        this.status = status;
        this.message = message;
    }

    public HttpStatus status() {
        return status;
    }

    public String message() {
        return message;
    }

    public static String required(String fieldLabel) {
        return REQUIRED_TEMPLATE.formatted(fieldLabel);
    }

    /** 정책 4-2 '저장 실패' · '조회 실패' (API 설계 1-5 INTERNAL_ERROR). */
    public static String internalErrorMessage(boolean readRequest) {
        return readRequest ? "불러오지 못했습니다. 다시 시도해 주세요." : "저장하지 못했습니다. 다시 시도해 주세요.";
    }
}
