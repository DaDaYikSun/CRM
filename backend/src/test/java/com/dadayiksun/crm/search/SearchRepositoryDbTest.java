package com.dadayiksun.crm.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;

import com.dadayiksun.crm.search.repository.SearchRepository;
import com.dadayiksun.crm.search.service.SearchQuery;
import com.dadayiksun.crm.support.RealDbTest;

/** 이름 + 번호 뒤 4자리 검색 SQL을 실제 MySQL로 본다 (정책 4-2 '검색 결과 많음' 안내, PR #481 CodeRabbit 리뷰) */
@Tag("db")
@EnabledIf("com.dadayiksun.crm.support.TestDatabase#available")
class SearchRepositoryDbTest extends RealDbTest {

    @Autowired
    private SearchRepository repository;

    @Test
    void 이름_뒤에_번호_뒤_4자리를_붙이면_둘_다_맞는_아이만_찾는다() {
        long desk = staff("데스크");
        long g = guardian(desk, "OK"); // 번호 01000000000 → 뒤 4자리 0000
        // 이름이 숫자로 끝나면 뒤 4자리와 붙어 숫자 5자리가 되어 (이름 + 4자리)로 읽히지 않는다 (SearchQuery.nameWithLast4): 글자로 끝낸다
        String name = "검색" + UUID.randomUUID().toString().substring(0, 6) + "봄";
        jdbc.update("UPDATE guardian SET name = ? WHERE guardian_id = ?", name, g);
        long p = pet(g, "보리", desk);

        assertThat(repository.find(SearchQuery.parse(name + " 0000"), 5, 0))
                .anySatisfy(item -> assertThat(item.petId()).isEqualTo(p));
        assertThat(repository.find(SearchQuery.parse(name + " 1111"), 5, 0))
                .noneSatisfy(item -> assertThat(item.petId()).isEqualTo(p));
    }
}
