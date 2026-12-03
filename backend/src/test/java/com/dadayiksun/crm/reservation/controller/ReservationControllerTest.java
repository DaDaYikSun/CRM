package com.dadayiksun.crm.reservation.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.dadayiksun.crm.common.error.ApiException;

import com.dadayiksun.crm.auth.domain.CurrentStaff;
import com.dadayiksun.crm.auth.domain.Role;
import com.dadayiksun.crm.reservation.dto.ReservationDtos.Groomer;
import com.dadayiksun.crm.reservation.dto.ReservationDtos.ReservationLine;
import com.dadayiksun.crm.reservation.dto.ReservationDtos.VaccineType;
import com.dadayiksun.crm.reservation.service.ReservationService;

/** 예약표 칸 가리기 (#432, POL-RSV-003 · POL-ACC-011): 미용사에게는 보호자 이름 · 연락 연결을 가린다 */
class ReservationControllerTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 4);
    private static final ReservationLine LINE = new ReservationLine(31L, 12L, "보리", "김보호", "0000", "VACCINE",
            List.of(new VaccineType(1L, "종합백신")), DAY, "10:30", "11:00", null, "BOOKED", "예민함", true);

    private final ReservationService service = mock(ReservationService.class);
    private final ReservationController controller = new ReservationController(service);

    @Test
    void 미용사에게는_보호자_이름과_연락_연결을_가리고_나머지는_그대로() {
        when(service.lines(DAY, DAY, null, null)).thenReturn(List.of(LINE));

        ReservationLine seen = controller.lines(DAY, DAY, null, null, new CurrentStaff(5L, Role.GROOMER)).data().get(0);

        assertThat(seen.guardianName()).isNull();
        assertThat(seen.fromContact()).isNull();
        assertThat(seen.petName()).isEqualTo("보리");
        assertThat(seen.phoneLast4()).isEqualTo("0000");
        assertThat(seen.vaccineTypes()).extracting(VaccineType::name).containsExactly("종합백신");
        assertThat(seen.memo()).isEqualTo("예민함");
    }

    @Test
    void 데스크와_관리자는_모든_칸을_본다() {
        ReservationLine groomed = new ReservationLine(32L, 13L, "콩이", "이보호", "1111", "GROOMING", List.of(), DAY,
                "11:00", "12:00", new Groomer(5L, "박미용"), "BOOKED", null, false);
        when(service.lines(DAY, DAY, null, null)).thenReturn(List.of(LINE, groomed));

        for (Role role : List.of(Role.DESK, Role.ADMIN)) {
            List<ReservationLine> seen = controller.lines(DAY, DAY, null, null, new CurrentStaff(3L, role)).data();
            assertThat(seen).containsExactly(LINE, groomed);
        }
    }

    @Test
    void 노쇼_수는_데스크와_관리자에게만_알려_준다() {
        when(service.noShowCount(9L)).thenReturn(2);

        for (Role role : List.of(Role.DESK, Role.ADMIN)) {
            assertThat(controller.noShowCount(9L, new CurrentStaff(3L, role)).data().count()).isEqualTo(2);
        }
        assertThatThrownBy(() -> controller.noShowCount(9L, new CurrentStaff(5L, Role.GROOMER)))
                .isInstanceOf(ApiException.class);
    }
}
