package com.dadayiksun.crm.customer;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Locale;
import java.util.stream.Stream;

import org.hibernate.annotations.DynamicUpdate;
import org.junit.jupiter.api.Test;

import com.dadayiksun.crm.customer.domain.Pet;

import jakarta.persistence.Column;

/**
 * pet의 미용 주기 칸(groom_interval_days · groom_interval_basis) 주인은 cycle이고 JDBC로 쓴다 (K17, #144).
 * customer의 JPA 엔티티 {@code Pet}이 이 칸을 매핑하거나 {@code @DynamicUpdate}가 빠지면, 프로필 저장이 cycle이 쓴 값을
 * 옛 값으로 덮는다. 실제 MySQL에서 매핑 + {@code @DynamicUpdate} 없음이면 NULL로 덮이는 것을 봤다 (#646).
 * 꼭 읽어야 하면 매핑하지 말고 지금처럼 JDBC로 읽는다 ({@code PetDetailReader}).
 * 소스 글자가 아니라 컴파일된 클래스를 본다: 주석으로 막은 애너테이션 · 칸은 통과시키지 않는다 (PR #650 리뷰).
 */
class PetColumnOwnerGuardTest {

    @Test
    void Pet_엔티티는_cycle이_쓰는_미용_주기_칸을_매핑하지_않는다() {
        assertThat(Arrays.stream(Pet.class.getDeclaredFields()).flatMap(PetColumnOwnerGuardTest::names))
                .as("미용 주기 칸은 cycle이 JDBC로 쓴다. Pet에 매핑하면 프로필 저장이 그 값을 덮는다 (K17, #646)")
                .noneMatch(name -> name.contains("groominterval"));
    }

    @Test
    void Pet_엔티티는_바뀐_칸만_UPDATE한다() {
        assertThat(Pet.class.isAnnotationPresent(DynamicUpdate.class))
                .as("@DynamicUpdate가 없으면 모든 칸을 UPDATE해 다른 곳이 쓴 칸을 덮는다 (PR #283, #646)")
                .isTrue();
    }

    /** 필드 이름과 @Column(name)을 둘 다, 글자 · 숫자만 남겨 소문자로: 명명 전략이 점 · 대문자를 밑줄로 바꿔도 잡는다 (PR #650 리뷰) */
    private static Stream<String> names(Field field) {
        Column column = field.getAnnotation(Column.class);
        return Stream.of(field.getName(), column == null ? "" : column.name())
                .map(n -> n.replaceAll("[^A-Za-z0-9]", "").toLowerCase(Locale.ROOT));
    }
}
