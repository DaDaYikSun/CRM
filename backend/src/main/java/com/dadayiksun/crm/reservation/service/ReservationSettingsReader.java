package com.dadayiksun.crm.reservation.service;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.dadayiksun.crm.common.setting.SettingService;
import com.dadayiksun.crm.reservation.domain.ReservationSettings;

/**
 * 예약 설정값 9행을 읽는다 (setting 'RESERVATION_*', DB 설계 4-8, POL-RSV-004 · 006 · 007). 숫자를 코드에 박지 않는다 (CLAUDE.md 3번).
 * 키는 예약 도메인 것이라 common의 SettingKey가 아니라 여기 둔다 (K16 ③).
 */
@Component
public class ReservationSettingsReader {

    static final String OPEN_TIME = "RESERVATION_OPEN_TIME";
    static final String CLOSE_TIME = "RESERVATION_CLOSE_TIME";
    static final String CLOSED_WEEKDAYS = "RESERVATION_CLOSED_WEEKDAYS";
    static final String VACCINE_MINUTES = "RESERVATION_VACCINE_MINUTES";
    static final String GROOM_MINUTES_PREFIX = "RESERVATION_GROOM_MINUTES_";
    static final String VACCINE_PER_SLOT = "RESERVATION_VACCINE_PER_SLOT";
    /** 털 유형 code (coat_type, 네 가지 고정 T1) */
    static final String[] COAT_CODES = {"SHORT", "MEDIUM", "LONG", "CURLY"};

    private final SettingService settings;

    public ReservationSettingsReader(SettingService settings) {
        this.settings = settings;
    }

    public ReservationSettings read() {
        Map<String, Integer> groom = new LinkedHashMap<>();
        for (String code : COAT_CODES) {
            groom.put(code, settings.getInt(GROOM_MINUTES_PREFIX + code));
        }
        return new ReservationSettings(LocalTime.parse(settings.getString(OPEN_TIME)),
                LocalTime.parse(settings.getString(CLOSE_TIME)), closedDays(settings.getString(CLOSED_WEEKDAYS)),
                settings.getInt(VACCINE_MINUTES), groom, settings.getInt(VACCINE_PER_SLOT));
    }

    /** "SUN" · "SAT,SUN" · "" → 요일 집합. 요일 이름은 MON~SUN 세 글자 */
    static Set<DayOfWeek> closedDays(String value) {
        Set<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
        if (value == null || value.isBlank()) {
            return days;
        }
        Arrays.stream(value.split(",")).map(String::trim).filter(s -> !s.isEmpty())
                .forEach(s -> days.add(Arrays.stream(DayOfWeek.values())
                        // 세 글자와 똑같을 때만: "S"가 SATURDAY로 잡히면 설정 실수가 숨는다 (PR #466 CodeRabbit 리뷰)
                        .filter(d -> d.name().substring(0, 3).equals(s.toUpperCase(java.util.Locale.ROOT)))
                        .findFirst()
                        .orElseThrow(() -> new IllegalStateException("모르는 요일: " + s))));
        return days;
    }
}
