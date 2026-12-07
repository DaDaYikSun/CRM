package com.dadayiksun.crm.reservation.domain;

import java.time.LocalDate;
import java.time.LocalTime;

import com.dadayiksun.crm.contact.domain.MessageFormat;
import com.dadayiksun.crm.cycle.domain.ServiceType;

/**
 * 예약 전날 안내 문자 문구 (정책 4-3 [제안], POL-RSV-017). 설정 없이 고정 문구다 (안 1, 정책 담당 결정 전).
 * {예약일}은 {예정일} 형식, {예약 시각}은 '오후 2시 30분'.
 */
public final class ReservationReminderMessage {

    /** 야간 경고 시간(POL-CNT-007): 21시 이상 또는 8시 전에는 보내지 않는다 */
    public static boolean isNight(LocalTime now) {
        return now.getHour() >= 21 || now.getHour() < 8;
    }

    /** @param vaccineName 접종 종류가 하나일 때만 이름, 아니면 null */
    public static String build(String hospitalName, String petName, ServiceType serviceType, String vaccineName,
            LocalDate reservedOn, LocalDate today, LocalTime start, String hospitalPhone) {
        String service = serviceType == ServiceType.GROOMING ? "미용" : vaccineName == null ? "접종" : vaccineName + " 접종";
        return MessageFormat.fitSmsBody("[" + hospitalName + "] " + petName + "의 " + service + " 예약 안내입니다. "
                + MessageFormat.dueDate(reservedOn, today) + " " + time(start) + "에 방문해 주세요. 변경은 "
                + MessageFormat.hospitalPhone(hospitalPhone) + "로 알려 주세요.");
    }

    static String time(LocalTime t) {
        int h = t.getHour() % 12 == 0 ? 12 : t.getHour() % 12;
        return (t.getHour() < 12 ? "오전 " : "오후 ") + h + "시" + (t.getMinute() == 0 ? "" : " " + t.getMinute() + "분");
    }

    private ReservationReminderMessage() {
    }
}
