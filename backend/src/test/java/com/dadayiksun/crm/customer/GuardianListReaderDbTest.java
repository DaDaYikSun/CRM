package com.dadayiksun.crm.customer;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;

import com.dadayiksun.crm.common.response.PageResponse;
import com.dadayiksun.crm.common.web.PageQuery;
import com.dadayiksun.crm.customer.dto.GuardianListLine;
import com.dadayiksun.crm.customer.service.GuardianListReader;
import com.dadayiksun.crm.support.RealDbTest;

/** 고객관리 '전체' 탭 SQL을 실제 MySQL로 본다 (#463): 이름순 10명씩, 무지개다리 · 연락 원치 않음 보호자도 넣는다. */
@Tag("db")
@EnabledIf("com.dadayiksun.crm.support.TestDatabase#available")
class GuardianListReaderDbTest extends RealDbTest {

    @Autowired
    private GuardianListReader reader;

    @Test
    void 이름순_10명씩이고_무지개다리_아이만_있거나_연락_원치_않음인_보호자도_보인다() {
        long desk = staff("데스크");
        long g = guardian(desk, "OK");
        // '!'는 한글보다 앞에 정렬돼 첫 쪽에 온다
        String name = "!고객-" + UUID.randomUUID().toString().substring(0, 8);
        jdbc.update("UPDATE guardian SET name = ?, tag_no_contact = 1 WHERE guardian_id = ?", name, g);
        long bori = pet(g, "보리", desk);
        rainbow(bori);

        PageResponse<GuardianListLine> page = reader.list(PageQuery.parse("1"));

        assertThat(page.size()).isEqualTo(10);
        assertThat(page.items()).hasSizeLessThanOrEqualTo(10);
        assertThat(page.total()).isEqualTo(jdbc.queryForObject("SELECT COUNT(*) FROM guardian", Long.class));
        assertThat(page.items()).anySatisfy(line -> {
            assertThat(line.guardianId()).isEqualTo(g);
            assertThat(line.phoneLast4()).isEqualTo("0000");
            assertThat(line.noContact()).isTrue();
            assertThat(line.pets()).singleElement().satisfies(p -> {
                assertThat(p.name()).isEqualTo("보리");
                assertThat(p.status()).isEqualTo("RAINBOW");
            });
            assertThat(line.nextDueDate()).isNull(); // 무지개다리 아이의 예정은 세지 않는다
        });
    }
}
