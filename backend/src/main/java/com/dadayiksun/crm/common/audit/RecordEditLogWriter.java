package com.dadayiksun.crm.common.audit;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 기록 수정 이력 (C20, POL-DATA-006, NFR-DATA-002, DB 설계 4-14). {@code change_log}에 {@code RECORD_EDIT}로 추가만 한다.
 * 연락 · 방문 기록 수정(#178)이 같이 쓴다. 이슈 #178이 '수정 이력 공용 기록은 common에 추가'로 정했다.
 * 누가 무엇을 고칠 수 있는지(본인 · 당일)는 여기서 판단하지 않는다. 그 규칙은 기록의 주인 도메인(visit · contact)이 한다 (K16 ③).
 * 바뀐 칸만 before / after에 넣고, 바뀐 칸이 없으면 쓰지 않는다.
 */
@Component
public class RecordEditLogWriter {

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public RecordEditLogWriter(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** 바뀐 칸만 남긴 전 · 후 값. 둘 다 비었으면 바뀐 것이 없다 */
    public record Changes(Map<String, Object> before, Map<String, Object> after) {

        public boolean isEmpty() {
            return after.isEmpty();
        }
    }

    /** after에 있는 칸 중 before와 값이 다른 칸만 고른다. 값이 null인 칸도 담는다 (지운 메모 등) */
    public static Changes changes(Map<String, ?> before, Map<String, ?> after) {
        Map<String, Object> changedBefore = new LinkedHashMap<>();
        Map<String, Object> changedAfter = new LinkedHashMap<>();
        after.forEach((field, value) -> {
            if (!Objects.equals(before.get(field), value)) {
                changedBefore.put(field, before.get(field));
                changedAfter.put(field, value);
            }
        });
        return new Changes(changedBefore, changedAfter);
    }

    /**
     * @param targetType change_log.target_type (VISIT · CONTACT_LOG)
     * @param targetId   고친 기록의 ID
     * @param staffId    고친 직원 (POL-DATA-006 '고친 직원')
     * @return 이력을 남겼으면 true (바뀐 칸이 있었다)
     */
    public boolean log(String targetType, long targetId, Changes changes, long staffId) {
        if (changes.isEmpty()) {
            return false;
        }
        // created_at은 DB 기본값(연결 시간대 +09:00, backend/README '시간대')으로 한국 시간이 들어간다
        jdbc.update("INSERT INTO change_log (category, target_type, target_id, before_json, after_json, created_by)"
                + " VALUES ('RECORD_EDIT', ?, ?, ?, ?, ?)", targetType, String.valueOf(targetId),
                toJson(changes.before()), toJson(changes.after()), staffId);
        return true;
    }

    private String toJson(Map<String, Object> map) {
        try {
            return json.writeValueAsString(map);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
