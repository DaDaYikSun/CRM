package com.dadayiksun.crm.support;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** 로컬 MySQL로 통합 테스트를 돌릴 때 개발용 스키마를 가리키지 않게 막는다 (#234) */
class TestDatabaseTest {

    @Test
    void 스키마_이름이_test로_끝나면_통과한다() {
        assertThatCode(() -> TestDatabase.requireTestSchema(
                "jdbc:mysql://localhost:3306/vet_crm_test?serverTimezone=Asia/Seoul")).doesNotThrowAnyException();
    }

    @Test
    void 개발용_스키마를_가리키면_멈춘다() {
        assertThatThrownBy(() -> TestDatabase.requireTestSchema("jdbc:mysql://localhost:3306/vet_crm"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("_test");
        assertThatThrownBy(() -> TestDatabase.requireTestSchema("jdbc:mysql://localhost:3306/"))
                .isInstanceOf(IllegalStateException.class);
    }
}
