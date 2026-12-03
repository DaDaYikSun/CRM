package com.dadayiksun.crm.reservation.service;

import java.time.Duration;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.dadayiksun.crm.common.audit.RuleChangeLogWriter;
import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.common.response.ErrorResponse;
import com.dadayiksun.crm.common.setting.SettingService;
import com.dadayiksun.crm.reservation.domain.ReservationRules;
import com.dadayiksun.crm.reservation.dto.ReservationDtos.SettingsResponse;

/**
 * B-03 예약 설정 저장 (#439, FR-RSV-008, POL-RSV-004 · 006 · 007). 예약 설정값(setting 'RESERVATION_*')의 주인은 reservation이다.
 * 바꾼 값만 저장하고 하나하나 설정 변경 이력에 남긴다 (FR-ADM-006). 이미 잡힌 예약은 저장된 시각 그대로 둔다 (POL-RSV-006 · 007).
 * 영업시간 밖으로 나간 예약의 '확인 필요'(POL-RSV-023)는 다음 단계라 하지 않는다.
 */
@Service
public class ReservationSettingsService {

    private static final List<String> WEEKDAYS = List.of("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN");
    /** 걸리는 시간 상한: 하루 영업시간을 넘을 수 없다는 뜻의 안전값 (정책 값 아님) */
    private static final int MAX_MINUTES = 24 * 60;

    private final SettingService settings;
    private final RuleChangeLogWriter changeLog;
    private final ReservationService reservations;

    public ReservationSettingsService(SettingService settings, RuleChangeLogWriter changeLog,
            ReservationService reservations) {
        this.settings = settings;
        this.changeLog = changeLog;
        this.reservations = reservations;
    }

    @Transactional
    public SettingsResponse save(SettingsResponse in) {
        List<ErrorResponse.FieldError> errors = new ArrayList<>();
        LocalTime open = time(in.openTime(), "openTime", errors);
        LocalTime close = time(in.closeTime(), "closeTime", errors);
        if (open != null && close != null && !open.isBefore(close)) {
            errors.add(invalid("closeTime"));
        }
        int dayMinutes = open != null && close != null && open.isBefore(close)
                ? (int) Duration.between(open, close).toMinutes() : MAX_MINUTES;
        Set<String> closed = new LinkedHashSet<>();
        if (in.closedWeekdays() == null) {
            errors.add(invalid("closedWeekdays"));
        } else {
            for (String d : in.closedWeekdays()) {
                String day = d == null ? "" : d.trim().toUpperCase();
                if (!WEEKDAYS.contains(day)) {
                    errors.add(invalid("closedWeekdays"));
                    break;
                }
                closed.add(day);
            }
            if (closed.size() == WEEKDAYS.size()) {
                errors.add(invalid("closedWeekdays")); // 매일 쉬면 예약을 받을 날이 없다
            }
        }
        minutes(in.vaccineMinutes(), "vaccineMinutes", dayMinutes, errors);
        Map<String, Integer> groom = new LinkedHashMap<>();
        for (String code : ReservationSettingsReader.COAT_CODES) {
            Integer m = in.groomMinutes() == null ? null : in.groomMinutes().get(code);
            minutes(m, "groomMinutes." + code, dayMinutes, errors);
            groom.put(code, m);
        }
        if (in.vaccinePerSlot() < 1) {
            errors.add(new ErrorResponse.FieldError("vaccinePerSlot", ErrorCode.RULE_VALUE_INVALID.message()));
        }
        if (!errors.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, errors.get(0).message(), List.copyOf(errors));
        }
        // 예약 저장과 같은 행을 먼저 잠가, 설정을 바꾸는 사이 예약이 옛 값으로 저장되지 않게 한다 (DB 설계 4-16 아래)
        try {
            settings.lockForUpdate(ReservationSettingsReader.OPEN_TIME);
        } catch (org.springframework.dao.PessimisticLockingFailureException e) {
            throw new ApiException(ErrorCode.RESERVATION_CONFLICT); // 예약 저장이 행을 오래 잡고 있으면 500 대신 400 (예약 쪽 lockSafe와 같게)
        }
        String closedValue = WEEKDAYS.stream().filter(closed::contains).reduce((a, b) -> a + "," + b).orElse("");
        saveString(ReservationSettingsReader.OPEN_TIME, ReservationService.hhmm(open));
        saveString(ReservationSettingsReader.CLOSE_TIME, ReservationService.hhmm(close));
        saveString(ReservationSettingsReader.CLOSED_WEEKDAYS, closedValue);
        saveInt(ReservationSettingsReader.VACCINE_MINUTES, in.vaccineMinutes());
        groom.forEach((code, m) -> saveInt(ReservationSettingsReader.GROOM_MINUTES_PREFIX + code, m));
        saveInt(ReservationSettingsReader.VACCINE_PER_SLOT, in.vaccinePerSlot());
        return reservations.settings();
    }

    private void saveString(String key, String value) {
        if (changeLog.log("SETTING", key, Map.of("value", settings.getString(key)), Map.of("value", value))) {
            settings.updateString(key, value, changeLog.currentStaffId());
        }
    }

    private void saveInt(String key, int value) {
        if (changeLog.log("SETTING", key, Map.of("value", settings.getInt(key)), Map.of("value", value))) {
            settings.updateInt(key, value, changeLog.currentStaffId());
        }
    }

    /** HH:mm이고 30분 칸의 시작이어야 한다 (POL-RSV-005) */
    private static LocalTime time(String raw, String field, List<ErrorResponse.FieldError> errors) {
        try {
            LocalTime t = LocalTime.parse(raw == null ? "" : raw.trim());
            if (t.getSecond() == 0 && t.getMinute() % ReservationRules.SLOT_MINUTES == 0) {
                return t;
            }
        } catch (DateTimeParseException e) {
            // 아래에서 오류로
        }
        errors.add(invalid(field));
        return null;
    }

    /** 1분 이상, 30분 단위(칸에 맞게, POL-RSV-005 · 006), 하루 영업시간 이하 */
    private static void minutes(Integer m, String field, int dayMinutes, List<ErrorResponse.FieldError> errors) {
        if (m == null || m < 1) {
            errors.add(new ErrorResponse.FieldError(field, ErrorCode.RULE_VALUE_INVALID.message()));
        } else if (m % ReservationRules.SLOT_MINUTES != 0 || m > dayMinutes) {
            errors.add(invalid(field));
        }
    }

    private static ErrorResponse.FieldError invalid(String field) {
        return new ErrorResponse.FieldError(field, ErrorCode.VALIDATION_FALLBACK_MESSAGE);
    }
}
