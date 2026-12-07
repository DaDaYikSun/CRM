package com.dadayiksun.crm.contact.service;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.dadayiksun.crm.contact.domain.MessageFormat;
import com.dadayiksun.crm.contact.repository.ContactLogRepository;
import com.dadayiksun.crm.contact.repository.ContactQuery;
import com.dadayiksun.crm.cycle.domain.ServiceType;

/**
 * 안내 문자 모의 발송 기록 (POL-CNT-005, DB 설계 4-11). 2일차 문자(#154)와 [문자 보내기](#174)가 같이 쓴다.
 * 보호자에게 한 통, 기록 한 행. 접종 항목이 있으면 예정일이 가장 이른 접종으로, 없으면 미용으로 문구를 채운다 (T4).
 * 예정일이 같은 접종이 여럿이면 주요 접종(종합백신 등)을 먼저 고른다 ('심장사상충 예방약 접종 예정일' 같은 문구를 피함, #174 결정).
 * 문구 칸은 {@link MessageRenderer}(C18, #180)가 채운다. [문자 보내기] 미리보기도 같은 고르기 · 채우기를 쓴다 (FR-CNT-007).
 * 부르는 쪽 트랜잭션 안에서 기록만 남기고, {@code SmsSender}는 커밋 뒤 {@link ContactSmsDispatcher}가 부른다 (K21).
 */
@Component
public class MockSmsWriter {

    private final ContactLogRepository logs;
    private final MessageRenderer renderer;

    public MockSmsWriter(ContactLogRepository logs, MessageRenderer renderer) {
        this.logs = logs;
        this.renderer = renderer;
    }

    /** 커밋 뒤에 보낼 문자 (모의 발송 기록은 이미 남김). template = VACCINE · GROOMING */
    public record PendingSms(String phone, String body, String template) {
    }

    /** @param items 한 보호자의 예정 항목들 (비어 있지 않음) */
    @Transactional(propagation = Propagation.MANDATORY)
    public PendingSms write(String groupId, List<ContactQuery.SmsTarget> items, LocalDateTime at, long staffId) {
        ContactQuery.SmsTarget target = pick(items);
        String template = target.serviceType().name(); // 문구 코드 = 서비스 이름 (message_template.template_code)
        String body = render(target);
        logs.insertMockSms(new ContactLogRepository.MockSmsRow(groupId, target.guardianId(), target.petId(),
                target.scheduleId(), template, body, at, staffId));
        return new PendingSms(target.phone(), body, template);
    }

    /** 기록하지 않고 채운 문구만 ([문자 보내기] 미리보기, FR-CNT-007). 기록하는 문구와 같다 */
    public PendingSms preview(List<ContactQuery.SmsTarget> items) {
        ContactQuery.SmsTarget target = pick(items);
        return new PendingSms(target.phone(), render(target), target.serviceType().name());
    }

    private static ContactQuery.SmsTarget pick(List<ContactQuery.SmsTarget> items) {
        return items.stream()
                .min(Comparator.comparing((ContactQuery.SmsTarget i) -> i.serviceType() != ServiceType.VACCINE)
                        .thenComparing(ContactQuery.SmsTarget::dueDate)
                        .thenComparing(i -> !i.majorVaccine()))
                .orElseThrow();
    }

    /** sms_body 1000자에서 자른 문구. 기록 · 발송 · 미리보기가 같은 문구를 쓴다 (#321, {@link MessageFormat#fitSmsBody}) */
    private String render(ContactQuery.SmsTarget target) {
        return MessageFormat.fitSmsBody(
                renderer.render(target.serviceType().name(), target.petName(), target.vaccineTypeName(), target.dueDate()));
    }
}
