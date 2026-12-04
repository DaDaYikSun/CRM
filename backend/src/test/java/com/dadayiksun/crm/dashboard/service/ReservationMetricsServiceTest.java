package com.dadayiksun.crm.dashboard.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;

import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.dashboard.repository.ReservationMetricsQuery;

/** 예약 지표의 기간 · 비율 · 분모 0 (정책 2-10 [제안], POL-ERR-008, #438). */
class ReservationMetricsServiceTest {

    private final ReservationMetricsQuery query = mock(ReservationMetricsQuery.class);
    private final KstClock clock = mock(KstClock.class);
    private final ReservationMetricsService service = new ReservationMetricsService(query, clock);

    @Test
    void 세_비율은_결과가_정해진_예약을_분모로_하고_분자_합이_분모다() {
        when(clock.today()).thenReturn(LocalDate.of(2026, 12, 10));
        when(query.counts(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)))
                .thenReturn(new ReservationMetricsQuery.Counts(6, 3, 1));

        var res = service.metrics(null, null); // 기본은 이번 달

        assertThat(res.from()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(res.to()).isEqualTo(LocalDate.of(2026, 12, 31));
        assertThat(res.visitRate().rate()).isEqualTo(0.6);
        assertThat(res.visitRate().numerator()).isEqualTo(6);
        assertThat(res.visitRate().denominator()).isEqualTo(10);
        assertThat(res.noShowRate().rate()).isEqualTo(0.3);
        assertThat(res.sameDayCancelRate().rate()).isEqualTo(0.1);
        verify(query).counts(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31));
    }

    @Test
    void 대상이_없으면_비율은_null이고_0퍼센트로_쓰지_않는다() {
        when(clock.today()).thenReturn(LocalDate.of(2026, 12, 10));
        when(query.counts(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)))
                .thenReturn(new ReservationMetricsQuery.Counts(0, 0, 0));

        var res = service.metrics("2026-11-01", "2026-11-30");

        assertThat(res.visitRate().rate()).isNull();
        assertThat(res.noShowRate().rate()).isNull();
        assertThat(res.sameDayCancelRate().denominator()).isZero();
    }

    @Test
    void 기간이_틀리면_400() {
        when(clock.today()).thenReturn(LocalDate.of(2026, 12, 10));

        assertThatThrownBy(() -> service.metrics("2026-12-31", "2026-12-01")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.metrics("x", null)).isInstanceOf(ApiException.class);
    }
}
