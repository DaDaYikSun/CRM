package com.dadayiksun.crm.view;

import java.time.LocalDate;
import java.time.OffsetDateTime;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 통합 타임라인 한 줄 (API 설계 3-5). 연락 줄만 {@code converted} · {@code mockSms}가 있다.
 * 기록 수정 창(S-07, #178)이 처음 값으로 쓰는 칸도 그 줄 종류에만 있다: 방문 줄 {@code broughtByPhone}(데려온 사람 번호, FR-VIS-004),
 * 연락 줄 {@code method} · {@code talkedWith} · {@code result} · {@code nextContactDate}. 값이 없으면 빠진다.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TimelineLine(Kind kind, Long id, LocalDate date, String summary, String memo, String staffName,
        OffsetDateTime recordedAt, boolean edited, boolean editable, Boolean converted, Boolean mockSms,
        String broughtByPhone, String method, String talkedWith, String result, LocalDate nextContactDate) {

    /** 기록 수정 창 값 없이 (#178 전 모양) */
    public TimelineLine(Kind kind, Long id, LocalDate date, String summary, String memo, String staffName,
            OffsetDateTime recordedAt, boolean edited, boolean editable, Boolean converted, Boolean mockSms) {
        this(kind, id, date, summary, memo, staffName, recordedAt, edited, editable, converted, mockSms, null, null,
                null, null, null);
    }

    public enum Kind {
        VACCINE, GROOMING, CONTACT
    }
}
