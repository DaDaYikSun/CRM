package com.dadayiksun.crm.contact.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.dadayiksun.crm.contact.repository.ContactResponseQuery;

/** 보호자 상세의 응답 패턴 '전화 N번 중 M번 받음' (FR-CUS-011, 정책 2-5 [제안]). 참고용이고 연락을 막지 않는다. */
@Service
public class ResponsePatternService {

    /** 정책 2-5 보이는 최소 횟수 [제안]: 센 연락이 이만큼 이상일 때만 준다 */
    static final long MIN_CALLS = 3;

    private final ContactResponseQuery query;

    public ResponsePatternService(ContactResponseQuery query) {
        this.query = query;
    }

    /** 센 연락이 {@link #MIN_CALLS}번보다 적으면 null */
    @Transactional(readOnly = true)
    public ResponsePattern pattern(long guardianId) {
        var counts = query.counts(guardianId);
        return counts.called() < MIN_CALLS ? null : new ResponsePattern(counts.called(), counts.answered());
    }

    public record ResponsePattern(long called, long answered) {
    }
}
