package com.dadayiksun.crm.reservation.service;

import java.time.LocalDate;
import java.time.LocalTime;

import com.dadayiksun.crm.visit.domain.ServiceType;

/**
 * 예약 전날 안내 문자 보내기 창구 (FR-RSV-009, POL-RSV-017). 문구와 발송은 contact가 구현한다.
 * reservation이 contact를 import하지 않게 창구를 이쪽에 둔다 (#620, 안 A).
 */
public interface ReminderSms {

    /** 실패하면 예외를 던진다. 트랜잭션 밖에서 부른다 (K16, K21) */
    void send(Reminder reminder);

    /** @param vaccineName 접종 종류가 하나일 때만 이름, 아니면 null */
    record Reminder(String phone, String hospitalName, String hospitalPhone, String petName, ServiceType serviceType,
            String vaccineName, LocalDate reservedOn, LocalDate today, LocalTime start) {
    }
}
