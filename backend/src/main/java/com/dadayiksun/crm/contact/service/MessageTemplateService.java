package com.dadayiksun.crm.contact.service;

import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.dadayiksun.crm.common.audit.RuleChangeLogWriter;
import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.common.response.ErrorResponse;
import com.dadayiksun.crm.contact.domain.MessageFormat;
import com.dadayiksun.crm.contact.dto.MessageTemplateItem;

/**
 * B-04 문자 문구 저장 · 되돌리기 (계약 C18, FR-ADM-008, POL-CNT-005, 정책 4-3, #180). {@code message_template}의 주인은 contact다
 * (API 설계 3-10, R4). 문구 검사도 여기서 한다.
 *
 * <ul>
 *   <li>{아이 이름}이나 {예정일}이 빠지면 400 TEMPLATE_PLACEHOLDER_MISSING (POL-CNT-005, DB 4-12 CHECK)</li>
 *   <li>칸마다 가장 긴 값으로 채운 문자가 sms_body 1000자를 넘으면 400 VALIDATION_FAILED (#321). 넘는 문구로는 모의 발송 기록이 실패한다</li>
 *   <li>저장 · 되돌리기는 body가 바뀐 때만 {@code change_log}에 RULE_CHANGE(MESSAGE_TEMPLATE / 코드)로 전 · 후 body를 남긴다
 *       (FR-ADM-006, DB 4-14). 같은 요청을 두 번 보내도 이력은 한 번</li>
 *   <li>message_template은 묶음 대표가 아니라 Repository 없이 JDBC로 쓴다 (K16 ④, ReportTemplateService와 같음)</li>
 * </ul>
 */
@Service
@Transactional
public class MessageTemplateService {

    static final String TARGET_TYPE = "MESSAGE_TEMPLATE";
    /** 컬럼 길이 (DB 4-12 body VARCHAR(1000)) */
    static final int BODY_MAX = 1000;

    private final JdbcTemplate jdbc;
    private final RuleChangeLogWriter changeLog;

    public MessageTemplateService(JdbcTemplate jdbc, RuleChangeLogWriter changeLog) {
        this.jdbc = jdbc;
        this.changeLog = changeLog;
    }

    /** 접종 안내 · 미용 안내 순 (ENUM 순서) */
    @Transactional(readOnly = true)
    public List<MessageTemplateItem> list() {
        return jdbc.queryForList("SELECT template_code, body, default_body FROM message_template ORDER BY template_code")
                .stream().map(MessageTemplateService::item).toList();
    }

    public MessageTemplateItem save(MessageTemplateItem.SaveRequest req) {
        if (req == null || !MessageFormat.isTemplateCode(req.code())) {
            throw invalid("code");
        }
        String body = req.body() == null ? "" : req.body().strip();
        if (!MessageFormat.hasRequiredPlaceholders(body)) {
            throw new ApiException(ErrorCode.TEMPLATE_PLACEHOLDER_MISSING);
        }
        // 채우기 전 길이 (DB 4-12)와, 칸마다 가장 긴 값으로 채운 문자 길이 (DB 4-11 sms_body, #321). 둘 다 공통 문구 (정책 4-2 '입력 값 오류')
        if (body.codePointCount(0, body.length()) > BODY_MAX
                || MessageFormat.longestFilledLength(req.code(), body) > MessageFormat.SMS_BODY_MAX) {
            throw invalid("body");
        }
        return change(req.code(), body);
    }

    /** [기본 문구로 되돌리기]: body를 default_body(정책 4-3 문구)로 (FR-ADM-008) */
    public MessageTemplateItem reset(String code) {
        if (!MessageFormat.isTemplateCode(code)) {
            throw new ApiException(ErrorCode.NOT_FOUND);
        }
        return change(code, null);
    }

    /** @param body 새 문구. null이면 기본 문구 */
    private MessageTemplateItem change(String code, String body) {
        // 동시에 저장하면 이력의 이전 값과 실제 저장 값이 어긋나지 않게, 읽기 전에 행을 잠근다 (ReportTemplateService와 같음)
        MessageTemplateItem before = item(jdbc.queryForList(
                "SELECT template_code, body, default_body FROM message_template WHERE template_code = ? FOR UPDATE",
                code).get(0));
        String next = body == null ? before.defaultBody() : body;
        if (changeLog.log(TARGET_TYPE, code, Map.of("body", before.body()), Map.of("body", next))) {
            jdbc.update("UPDATE message_template SET body = ?, updated_by = ? WHERE template_code = ?",
                    next, changeLog.currentStaffId(), code);
        }
        return new MessageTemplateItem(code, next, before.defaultBody());
    }

    private static MessageTemplateItem item(Map<String, Object> row) {
        return new MessageTemplateItem((String) row.get("template_code"), (String) row.get("body"),
                (String) row.get("default_body"));
    }

    private static ApiException invalid(String field) {
        return new ApiException(ErrorCode.VALIDATION_FAILED, ErrorCode.VALIDATION_FALLBACK_MESSAGE,
                List.of(new ErrorResponse.FieldError(field, ErrorCode.VALIDATION_FALLBACK_MESSAGE)));
    }
}
