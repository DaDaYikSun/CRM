package com.dadayiksun.crm.customer.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.customer.domain.Guardian;
import com.dadayiksun.crm.customer.repository.GuardianRepository;

/**
 * C22 번호 확인함 (FR-CUS-006, POL-REG-008, API 설계 3-3). '오늘'은 한국 날짜다.
 * PR #306(닫힘)에만 있던 테스트를 지금 코드(GuardianPhoneConfirmService)에 맞춰 옮겼다 (#325).
 */
class GuardianPhoneConfirmServiceTest {

    private GuardianRepository repo;
    private GuardianPhoneConfirmService service;

    @BeforeEach
    void setUp() {
        repo = mock(GuardianRepository.class);
        // UTC 11/29 15:30 = 한국 11/30 00:30. 서버 시계가 UTC여도 한국 날짜로 오늘을 정한다
        KstClock clock = new KstClock(Clock.fixed(Instant.parse("2026-11-29T15:30:00Z"), ZoneOffset.UTC));
        service = new GuardianPhoneConfirmService(repo, clock);
    }

    @Test
    void 번호_오류_보호자도_확인함이면_확인일은_한국_날짜_오늘_상태는_OK() {
        Guardian g = Guardian.register("송보호", "01000000000", true, false, LocalDate.of(2025, 3, 2), null);
        g.markPhoneWrong();
        when(repo.findLockedById(9L)).thenReturn(Optional.of(g));

        LocalDate confirmed = service.confirm(9L);

        assertThat(confirmed).isEqualTo(LocalDate.of(2026, 11, 30));
        assertThat(g.getPhoneCheckedAt()).isEqualTo(LocalDate.of(2026, 11, 30));
        assertThat(g.getPhone()).isEqualTo("01000000000"); // 번호는 그대로
        assertThat(g.getPhoneStatus()).isEqualTo("OK");
        assertThat(g.phoneCheckNeeded(LocalDate.of(2026, 11, 30))).isFalse();
    }

    @Test
    void 없는_보호자는_404() {
        when(repo.findLockedById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.confirm(99L))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.NOT_FOUND));
    }
}
