package com.dadayiksun.crm.customer.service;

import java.sql.Date;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.dadayiksun.crm.common.response.PageResponse;
import com.dadayiksun.crm.common.web.PageQuery;
import com.dadayiksun.crm.customer.dto.GuardianListLine;

/**
 * 고객관리 '전체' 탭: 모든 보호자를 이름순으로 10명씩 (#463, 2026-12-02 류다연 결정).
 * 무지개다리 아이만 있는 보호자, '연락 원치 않음' 보호자도 넣는다: 연락 대상 제외 규칙(POL-TGT)은 오늘 · 이번 주 · 누락 탭에만 쓴다.
 * 다음 예정일은 cycle의 {@code schedule}을 읽기만 하는 조회 전용 쿼리다 (K17 ②, 주인 cycle).
 */
@Service
public class GuardianListReader {

    /** 고객관리 목록은 한 쪽에 10개 (#463) */
    public static final int PAGE_SIZE = 10;

    private final NamedParameterJdbcTemplate jdbc;

    public GuardianListReader(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public PageResponse<GuardianListLine> list(PageQuery requested) {
        PageQuery q = requested.withSize(PAGE_SIZE);
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM guardian", Map.of(), Long.class);
        long count = total == null ? 0 : total;
        if (q.isBeyond(count)) {
            return PageResponse.of(List.of(), q, count);
        }
        List<Object[]> heads = jdbc.query("""
                SELECT g.guardian_id, g.name, RIGHT(g.phone, 4) AS last4, g.tag_no_contact,
                       (SELECT MIN(s.due_date) FROM schedule s JOIN pet p2 ON p2.pet_id = s.pet_id
                         WHERE p2.guardian_id = g.guardian_id AND p2.status = 'ACTIVE' AND s.status = 'OPEN') AS next_due
                  FROM guardian g
                 ORDER BY g.name, g.guardian_id
                 LIMIT :limit OFFSET :offset
                """, new MapSqlParameterSource("limit", q.limit()).addValue("offset", q.offset()),
                (rs, i) -> new Object[] {rs.getLong("guardian_id"), rs.getString("name"), rs.getString("last4"),
                        rs.getBoolean("tag_no_contact"), rs.getDate("next_due")});
        Map<Long, List<GuardianListLine.PetName>> pets = new HashMap<>();
        if (!heads.isEmpty()) {
            jdbc.query("SELECT pet_id, guardian_id, name, status FROM pet WHERE guardian_id IN (:ids) ORDER BY pet_id",
                    new MapSqlParameterSource("ids", heads.stream().map(h -> h[0]).toList()),
                    rs -> {
                        pets.computeIfAbsent(rs.getLong("guardian_id"), k -> new ArrayList<>())
                                .add(new GuardianListLine.PetName(rs.getLong("pet_id"), rs.getString("name"),
                                        rs.getString("status")));
                    });
        }
        List<GuardianListLine> items = heads.stream().map(h -> new GuardianListLine((Long) h[0], (String) h[1],
                (String) h[2], (Boolean) h[3], pets.getOrDefault((Long) h[0], List.of()),
                h[4] == null ? null : ((Date) h[4]).toLocalDate())).toList();
        return PageResponse.of(items, q, count);
    }
}
