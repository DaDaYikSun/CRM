package com.dadayiksun.crm.contact.service;

import java.time.LocalDate;

import org.springframework.stereotype.Component;

import com.dadayiksun.crm.common.setting.SettingKey;
import com.dadayiksun.crm.common.setting.SettingService;
import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.contact.domain.MessageFormat;
import com.dadayiksun.crm.contact.repository.ContactQuery;

/**
 * 문자 문구 채우기 (계약 C18 {@code MessageRenderer.render(code, pet, schedule)}, 정책 4-3, FR-CNT-007 · FR-ADM-008).
 * contact에 둔다 (admin에 두면 contact가 admin을 읽게 됨, API 설계 4장 R4). 2일차 문자 · [문자 보내기] · 미리보기가 같이 쓴다.
 * 지금 쓰는 문구(B-04에서 고친 값)와 병원 정보를 읽고, '오늘'은 한국 시간으로 판단한다 ('(지남)', CLAUDE.md 7번).
 */
@Component
public class MessageRenderer {

    private final ContactQuery query;
    private final SettingService settings;
    private final KstClock clock;

    public MessageRenderer(ContactQuery query, SettingService settings, KstClock clock) {
        this.query = query;
        this.settings = settings;
        this.clock = clock;
    }

    /**
     * @param code            VACCINE · GROOMING
     * @param petName         아이 이름
     * @param vaccineTypeName 접종 종류 이름. 미용이면 null
     * @param dueDate         그 주기의 예정일
     */
    public String render(String code, String petName, String vaccineTypeName, LocalDate dueDate) {
        return MessageFormat.fill(query.messageTemplate(code), new MessageFormat.Values(
                settings.getString(SettingKey.HOSPITAL_NAME), petName, vaccineTypeName,
                MessageFormat.dueDate(dueDate, clock.today()),
                MessageFormat.hospitalPhone(settings.getString(SettingKey.HOSPITAL_PHONE))));
    }
}
