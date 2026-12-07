package com.dadayiksun.crm.admin.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.dadayiksun.crm.admin.dto.AdminSettings;
import com.dadayiksun.crm.customer.service.RainbowHoldSettingService;
import com.dadayiksun.crm.cycle.service.CycleRuleService;

/**
 * B-03 기준값 저장을 묶는다 (FR-ADM-004, POL-ERR-006, K17, #617).
 * 누락 기준(cycle 주인)과 연락 보류 기간(customer 주인)은 각 주인 Service가 쓰고, 여기서는 한 트랜잭션으로 묶기만 한다.
 */
@Service
public class SettingsAdminService {

    private final CycleRuleService cycleRules;
    private final RainbowHoldSettingService rainbowHold;

    public SettingsAdminService(CycleRuleService cycleRules, RainbowHoldSettingService rainbowHold) {
        this.cycleRules = cycleRules;
        this.rainbowHold = rainbowHold;
    }

    public AdminSettings read() {
        return new AdminSettings(cycleRules.missThresholdDays(), rainbowHold.rainbowHoldDays());
    }

    /** 두 값을 한 트랜잭션으로: 하나가 틀리면 둘 다 저장하지 않는다 (POL-ERR-006) */
    @Transactional
    public AdminSettings save(AdminSettings body) {
        cycleRules.saveMissThresholdDays(body.missThresholdDays());
        rainbowHold.save(body.rainbowHoldDays());
        return read();
    }
}
