package com.dadayiksun.crm.contact.sms;

import org.springframework.stereotype.Component;

import com.dadayiksun.crm.contact.domain.ReservationReminderMessage;
import com.dadayiksun.crm.reservation.service.ReminderSms;

/** reservation의 예약 전날 안내 문자 창구를 문구 틀 · 문자 보내기로 채운다 (FR-RSV-009, POL-RSV-017, #620) */
@Component
public class ReservationReminderSms implements ReminderSms {

    private final SmsSender sms;

    public ReservationReminderSms(SmsSender sms) {
        this.sms = sms;
    }

    @Override
    public void send(Reminder r) {
        sms.send(r.phone(), ReservationReminderMessage.build(r.hospitalName(), r.petName(), r.serviceType(),
                r.vaccineName(), r.reservedOn(), r.today(), r.start(), r.hospitalPhone()));
    }
}
