package com.dadayiksun.crm.reservation.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.dadayiksun.crm.common.audit.RuleChangeLogWriter;
import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.common.setting.SettingService;
import com.dadayiksun.crm.reservation.dto.ReservationDtos.SettingsResponse;

/** B-03 예약 설정 저장 (#439, FR-RSV-008) */
class ReservationSettingsServiceTest {

    private final SettingService settings = mock(SettingService.class);
    private final RuleChangeLogWriter changeLog = mock(RuleChangeLogWriter.class);
    private final ReservationService reservations = mock(ReservationService.class);
    private final ReservationSettingsService service = new ReservationSettingsService(settings, changeLog, reservations);

    private static final Map<String, Integer> GROOM = Map.of("SHORT", 60, "MEDIUM", 60, "LONG", 120, "CURLY", 120);

    @BeforeEach
    void setUp() {
        when(settings.getString(any())).thenReturn("10:00");
        when(settings.getInt(any())).thenReturn(30);
        when(changeLog.log(any(), any(), any(), any())).thenReturn(true);
        when(changeLog.currentStaffId()).thenReturn(1L);
    }

    @Test
    void 바꾼_값을_저장하고_변경_이력에_남기며_쉬는_요일은_MON부터_SUN_순서로() {
        service.save(new SettingsResponse("09:30", "18:00", List.of("sun", "SAT"), 30, GROOM, 3));

        verify(settings).lockForUpdate(ReservationSettingsReader.OPEN_TIME);
        verify(settings).updateString(ReservationSettingsReader.OPEN_TIME, "09:30", 1L);
        verify(settings).updateString(ReservationSettingsReader.CLOSED_WEEKDAYS, "SAT,SUN", 1L);
        verify(settings).updateInt(ReservationSettingsReader.GROOM_MINUTES_PREFIX + "LONG", 120, 1L);
        verify(settings).updateInt(ReservationSettingsReader.VACCINE_PER_SLOT, 3, 1L);
        verify(changeLog).log(eq("SETTING"), eq(ReservationSettingsReader.OPEN_TIME), any(), eq(Map.of("value", "09:30")));
    }

    @Test
    void 이력이_바뀐_것이_없다고_하면_그_값은_쓰지_않는다() {
        when(changeLog.log(any(), any(), any(), any())).thenReturn(false);
        service.save(new SettingsResponse("10:00", "19:00", List.of("SUN"), 30, GROOM, 2));
        verify(settings, never()).updateString(any(), any(), anyLong());
        verify(settings, never()).updateInt(any(), org.mockito.ArgumentMatchers.anyInt(), anyLong());
    }

    @Test
    void 틀린_값은_아무것도_저장하지_않고_칸마다_알린다() {
        // 여는 시각이 닫는 시각보다 늦음 · 30분 칸이 아닌 시각 · 0분 · 30분 단위가 아님 · 매일 쉼 · 한 칸 0마리
        assertThatThrownBy(() -> service.save(new SettingsResponse("19:00", "10:15",
                List.of("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN"), 0,
                Map.of("SHORT", 45, "MEDIUM", 60, "LONG", 120, "CURLY", 120), 0)))
                .satisfies(e -> {
                    ApiException ex = (ApiException) e;
                    assertThat(ex.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
                    assertThat(ex.fields()).extracting(f -> f.field()).contains("closeTime", "closedWeekdays",
                            "vaccineMinutes", "groomMinutes.SHORT", "vaccinePerSlot");
                });
        verify(settings, never()).lockForUpdate(any());
    }
}
