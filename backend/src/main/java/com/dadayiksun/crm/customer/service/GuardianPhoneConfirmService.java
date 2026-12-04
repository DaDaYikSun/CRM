package com.dadayiksun.crm.customer.service;

import java.time.LocalDate;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.customer.domain.Guardian;
import com.dadayiksun.crm.customer.repository.GuardianRepository;

/**
 * S-07 번호 확인 배너의 [확인함] (FR-CUS-006, C22, API 설계 3-3 {@code POST /api/guardians/{id}/phone-confirm}).
 * 번호는 그대로 두고 확인 날짜를 오늘(한국 날짜)로, 상태를 OK로 바꾼다. '번호 오류'도 이걸로 풀린다 (DB 설계 4-2).
 * 이벤트를 내지 않는다: 다른 도메인이 이 값을 듣지 않고, 대시보드 번호 오류 모음은 다음 조회 때 읽는다.
 */
@Service
public class GuardianPhoneConfirmService {

    private final GuardianRepository guardians;
    private final KstClock clock;

    public GuardianPhoneConfirmService(GuardianRepository guardians, KstClock clock) {
        this.guardians = guardians;
        this.clock = clock;
    }

    /** 없는 보호자면 404. 확인한 날(오늘)을 돌려준다 */
    @Transactional
    public LocalDate confirm(long guardianId) {
        Guardian g = guardians.findLockedById(guardianId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        LocalDate today = clock.today();
        g.confirmPhone(today);
        return today;
    }
}
