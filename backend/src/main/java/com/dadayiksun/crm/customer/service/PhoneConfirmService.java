package com.dadayiksun.crm.customer.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.customer.domain.Guardian;
import com.dadayiksun.crm.customer.dto.PhoneConfirmResponse;
import com.dadayiksun.crm.customer.repository.GuardianRepository;

/**
 * C22 번호 확인함 (S-07 번호 확인 배너의 [확인함], FR-CUS-006, POL-REG-008, API 설계 3-3).
 * {@code phone_checked_at = 오늘}(한국 날짜), {@code phone_status = 'OK'}. 번호는 바꾸지 않는다.
 * '번호 오류' 보호자도 [확인함]이면 OK로 돌아가 대시보드 번호 오류 모음(FR-DASH-004)에서 빠진다.
 * 같은 날 두 번 눌러도 값이 같아 결과가 같다.
 */
@Service
public class PhoneConfirmService {

    private final GuardianRepository guardians;
    private final KstClock clock;

    public PhoneConfirmService(GuardianRepository guardians, KstClock clock) {
        this.guardians = guardians;
        this.clock = clock;
    }

    /** 없는 보호자면 404 NOT_FOUND (정책 4-2). 응답은 트랜잭션 안에서 DTO로 만든다 (API 설계 1-5 보장 범위). */
    @Transactional
    public PhoneConfirmResponse confirm(Long guardianId) {
        Guardian g = guardians.findById(guardianId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        g.confirmPhone(clock.today());
        return new PhoneConfirmResponse(g.getPhoneCheckedAt());
    }
}
