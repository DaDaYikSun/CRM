package com.dadayiksun.crm.admin.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

import com.dadayiksun.crm.admin.dto.AdminSettings;
import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.customer.service.RainbowHoldSettingService;
import com.dadayiksun.crm.cycle.service.CycleRuleService;

/** B-03 기준값 저장 묶음 (FR-ADM-004, POL-ERR-006, #617). 트랜잭션은 이 Service가 연다. */
class SettingsAdminServiceTest {

    private final CycleRuleService cycleRules = mock(CycleRuleService.class);
    private final RainbowHoldSettingService rainbowHold = mock(RainbowHoldSettingService.class);
    private final SettingsAdminService service = new SettingsAdminService(cycleRules, rainbowHold);

    @Test
    void 저장은_이_Service의_트랜잭션_안에서_한다() throws Exception {
        assertThat(SettingsAdminService.class.getMethod("save", AdminSettings.class)
                .isAnnotationPresent(Transactional.class)).isTrue();
    }

    @Test
    void 두_값을_각_주인_Service로_저장하고_저장된_값을_돌려준다() {
        when(cycleRules.missThresholdDays()).thenReturn(14);
        when(rainbowHold.rainbowHoldDays()).thenReturn(30);

        AdminSettings saved = service.save(new AdminSettings(14, 30));

        verify(cycleRules).saveMissThresholdDays(14);
        verify(rainbowHold).save(30);
        assertThat(saved).isEqualTo(new AdminSettings(14, 30));
    }

    @Test
    void 앞의_값이_틀리면_뒤의_값은_저장하지_않고_예외가_그대로_나간다() {
        doThrow(new ApiException(ErrorCode.RULE_VALUE_INVALID)).when(cycleRules).saveMissThresholdDays(0);

        assertThatThrownBy(() -> service.save(new AdminSettings(0, 30))).isInstanceOf(ApiException.class);

        verify(rainbowHold, never()).save(any());
    }
}
