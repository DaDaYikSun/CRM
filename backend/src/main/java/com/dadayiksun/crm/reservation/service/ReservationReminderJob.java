package com.dadayiksun.crm.reservation.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.dadayiksun.crm.common.setting.SettingKey;
import com.dadayiksun.crm.common.setting.SettingService;
import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.contact.sms.SmsSender;
import com.dadayiksun.crm.reservation.domain.ReservationReminderMessage;
import com.dadayiksun.crm.reservation.repository.ReservationRepository;

/**
 * 예약 전날 18시(한국 시간) 안내 문자 (FR-RSV-009, POL-RSV-017). 문자는 트랜잭션 밖에서 보낸다 (K16, K21).
 * 한 통 보내기 직전에 보낸 시각을 남겨 두 번 보내지 않는다 (실패하면 되돌림). 실패한 예약은 다음 날 다시 시도하지 않는다 (예약이 이미 지나감).
 */
@Component
public class ReservationReminderJob {

    /** POL-RSV-017: 이 시각 이후에 만든 예약은 알림에서 뺀다 */
    static final LocalTime SEND_AT = LocalTime.of(18, 0);

    private static final Logger log = LoggerFactory.getLogger(ReservationReminderJob.class);

    private final ReservationRepository reservations;
    private final SettingService settings;
    private final SmsSender sms;
    private final KstClock clock;

    public ReservationReminderJob(ReservationRepository reservations, SettingService settings, SmsSender sms,
            KstClock clock) {
        this.reservations = reservations;
        this.settings = settings;
        this.sms = sms;
        this.clock = clock;
    }

    @Scheduled(cron = "0 0 18 * * *", zone = "Asia/Seoul")
    public int run() {
        LocalDateTime now = clock.now();
        if (ReservationReminderMessage.isNight(now.toLocalTime())) {
            return 0;
        }
        LocalDate today = now.toLocalDate();
        List<ReservationRepository.ReminderTarget> targets =
                reservations.findReminderTargets(today.plusDays(1), today.atTime(SEND_AT));
        if (targets.isEmpty()) {
            return 0;
        }
        String hospitalName = settings.getString(SettingKey.HOSPITAL_NAME);
        String hospitalPhone = settings.getString(SettingKey.HOSPITAL_PHONE);
        int sent = 0;
        for (ReservationRepository.ReminderTarget t : targets) {
            if (ReservationReminderMessage.isNight(clock.now().toLocalTime())) {
                break; // 오래 걸려 야간(POL-CNT-007)에 들어섰으면 남은 문자는 보내지 않는다
            }
            // 한 예약의 실패(잠금 대기 초과 등)가 다른 예약 발송을 막지 않게 예약별로 처리한다
            boolean marked = false;
            try {
                // 보내기 직전에 표시를 잡아, 그 사이 취소된 예약에는 보내지 않는다 (POL-RSV-017)
                if (!reservations.markReminderSent(t.reservationId(), clock.now())) {
                    continue;
                }
                marked = true;
                if (ReservationReminderMessage.isNight(clock.now().toLocalTime())) {
                    reservations.releaseReminder(t.reservationId()); // 표시를 기다리는 사이 야간이 됨
                    break;
                }
                sms.send(t.phone(), ReservationReminderMessage.build(hospitalName, t.petName(), t.serviceType(),
                        t.vaccineName(), t.reservedOn(), today, t.start(), hospitalPhone));
                sent++;
            } catch (RuntimeException e) {
                log.warn("예약 전날 안내 문자를 보내지 못했다 (reservationId={}): {}", t.reservationId(), e.toString());
                if (marked) {
                    try {
                        reservations.releaseReminder(t.reservationId());
                    } catch (RuntimeException re) {
                        log.warn("안내 표시를 되돌리지 못했다 (reservationId={}): {}", t.reservationId(), re.toString());
                    }
                }
            }
        }        return sent;
    }
}
