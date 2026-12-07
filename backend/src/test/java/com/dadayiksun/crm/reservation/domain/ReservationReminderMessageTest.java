package com.dadayiksun.crm.reservation.domain;

import com.dadayiksun.crm.cycle.domain.ServiceType;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalTime;

import org.junit.jupiter.api.Test;

class ReservationReminderMessageTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 3);

    @Test
    void 접종_종류가_하나면_종류를_붙인다() {
        String body = ReservationReminderMessage.build("돌아올동물병원", "초코", ServiceType.VACCINE, "종합백신",
                TODAY.plusDays(1), TODAY, LocalTime.of(14, 30), "0212345678");
        assertThat(body).isEqualTo("[돌아올동물병원] 초코의 종합백신 접종 예약 안내입니다. 12월 4일 오후 2시 30분에 방문해 주세요."
                + " 변경은 02-1234-5678로 알려 주세요.");
    }

    @Test
    void 미용과_종류_여럿_접종() {
        assertThat(ReservationReminderMessage.build("병원", "콩", ServiceType.GROOMING, null, TODAY.plusDays(1), TODAY,
                LocalTime.of(9, 0), "0212345678")).contains("콩의 미용 예약").contains("오전 9시에");
        assertThat(ReservationReminderMessage.build("병원", "콩", ServiceType.VACCINE, null, TODAY.plusDays(1), TODAY,
                LocalTime.of(12, 0), "0212345678")).contains("콩의 접종 예약").contains("오후 12시에");
    }

    @Test
    void 야간은_21시부터_다음날_8시_전() {
        assertThat(ReservationReminderMessage.isNight(LocalTime.of(18, 0))).isFalse();
        assertThat(ReservationReminderMessage.isNight(LocalTime.of(21, 0))).isTrue();
        assertThat(ReservationReminderMessage.isNight(LocalTime.of(7, 59))).isTrue();
        assertThat(ReservationReminderMessage.isNight(LocalTime.of(8, 0))).isFalse();
    }
}
