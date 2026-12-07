package com.dadayiksun.crm.customer;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

/**
 * pet의 미용 주기 칸(groom_interval_days · groom_interval_basis) 주인은 cycle이고 JDBC로 쓴다 (K17, #144).
 * customer의 JPA 엔티티 {@code Pet}이 이 칸을 매핑하거나 {@code @DynamicUpdate}가 빠지면, 프로필 저장이 cycle이 쓴 값을
 * 옛 값으로 덮는다. 실제 MySQL에서 매핑 + {@code @DynamicUpdate} 없음이면 NULL로 덮이는 것을 봤다 (#646).
 * 꼭 읽어야 하면 매핑하지 말고 지금처럼 JDBC로 읽는다 ({@code PetDetailReader}).
 */
class PetColumnOwnerGuardTest {

    private static final Path PET = Path.of("src/main/java/com/dadayiksun/crm/customer/domain/Pet.java");

    @Test
    void Pet_엔티티는_cycle이_쓰는_미용_주기_칸을_매핑하지_않는다() throws IOException {
        String source = Files.readString(PET, StandardCharsets.UTF_8);
        assertThat(source)
                .as("미용 주기 칸은 cycle이 JDBC로 쓴다. Pet에 매핑하면 프로필 저장이 그 값을 덮는다 (K17, #646)")
                .doesNotContainIgnoringCase("groom_interval")
                .doesNotContainIgnoringCase("groomInterval");
    }

    @Test
    void Pet_엔티티는_바뀐_칸만_UPDATE한다() throws IOException {
        assertThat(Files.readString(PET, StandardCharsets.UTF_8))
                .as("@DynamicUpdate가 없으면 모든 칸을 UPDATE해 다른 곳이 쓴 칸을 덮는다 (PR #283, #646)")
                .contains("@DynamicUpdate");
    }
}
