package com.dadayiksun.crm.visit.service;

import com.dadayiksun.crm.visit.domain.ServiceType;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;
import java.util.Arrays;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.dadayiksun.crm.auth.domain.CurrentStaff;
import com.dadayiksun.crm.auth.domain.Role;
import com.dadayiksun.crm.common.audit.RecordEditLogWriter;
import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.visit.repository.VisitRepository;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 방문 기록 수정 (FR-COM-004, POL-DATA-006 · 007, POL-ACC-011, FR-VIS-004, #178). 2026-11-25 00:05(한국 시간) 기준:
 * 자정 바로 뒤라 어제 23:59에 남긴 기록은 '지난 날의 기록'이다.
 */
class VisitEditServiceTest {

    private static final CurrentStaff DESK = new CurrentStaff(3L, Role.DESK);
    private static final CurrentStaff OTHER_DESK = new CurrentStaff(5L, Role.DESK);
    private static final CurrentStaff GROOMER = new CurrentStaff(4L, Role.GROOMER);
    private static final LocalDateTime TODAY_0001 = LocalDateTime.of(2026, 11, 25, 0, 1);
    private static final LocalDateTime YESTERDAY_2359 = LocalDateTime.of(2026, 11, 24, 23, 59);
    private static final ObjectMapper JSON = new ObjectMapper();

    private VisitServiceTest.FakeVisits visits;
    private JdbcTemplate jdbc;
    private VisitEditService service;

    @BeforeEach
    void setUp() {
        visits = new VisitServiceTest.FakeVisits();
        jdbc = mock(JdbcTemplate.class);
        KstClock clock = new KstClock(Clock.fixed(
                ZonedDateTime.of(2026, 11, 25, 0, 5, 0, 0, KstClock.ZONE).toInstant(), KstClock.ZONE));
        service = new VisitEditService(visits, new RecordEditLogWriter(jdbc, JSON), clock);
        // 15: 데스크(3)가 오늘 남긴 접종, 16: 데스크(3)가 어제 23:59에 남긴 접종, 17: 미용사(4)가 오늘 남긴 미용
        visits.editTargets.put(15L, new VisitRepository.EditTarget(15, ServiceType.VACCINE, "기침", null, 3L, TODAY_0001, false));
        visits.editTargets.put(16L, new VisitRepository.EditTarget(16, ServiceType.VACCINE, "기침", null, 3L, YESTERDAY_2359, false));
        visits.editTargets.put(17L, new VisitRepository.EditTarget(17, ServiceType.GROOMING, null, null, 4L, TODAY_0001, false));
    }

    private static JsonNode body(String json) {
        try {
            return JSON.readTree(json);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private void assertRejected(long visitId, CurrentStaff staff, ErrorCode code) {
        assertThatThrownBy(() -> service.edit(visitId, body("{\"memo\":\"고침\"}"), staff))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo(code));
        assertThat(visits.updates).isEmpty();
        verifyNoInteractions(jdbc);
    }

    @Test
    void 오늘_내_기록을_고치면_수정됨이_되고_바뀐_칸의_전후_값과_고친_직원을_이력으로_남긴다() {
        VisitEditService.Response r = service.edit(15, body("""
                { "memo": "기침, 다음 접종 때 확인", "broughtByPhone": "010-0000-0001" }"""), DESK);

        assertThat(r.edited()).isTrue();
        assertThat(visits.updates.get(15L)).isEqualTo(Arrays.asList("기침, 다음 접종 때 확인", "01000000001", 3L));
        verify(jdbc).update(contains("'RECORD_EDIT'"), eq("VISIT"), eq("15"),
                eq("{\"memo\":\"기침\",\"broughtByPhone\":null}"),
                eq("{\"memo\":\"기침, 다음 접종 때 확인\",\"broughtByPhone\":\"0001\"}"), eq(3L));
    }

    @Test
    void 데려온_사람_번호는_기록에는_전체로_이력에는_뒤_4자리만_남긴다() {
        visits.editTargets.put(18L, new VisitRepository.EditTarget(18, ServiceType.GROOMING, null, "01000000001", 3L,
                TODAY_0001, false));
        service.edit(18, body("{ \"broughtByPhone\": \"010-0000-0002\" }"), DESK);

        assertThat(visits.updates.get(18L)).isEqualTo(Arrays.asList(null, "01000000002", 3L));
        verify(jdbc).update(contains("'RECORD_EDIT'"), eq("VISIT"), eq("18"), eq("{\"broughtByPhone\":\"0001\"}"),
                eq("{\"broughtByPhone\":\"0002\"}"), eq(3L)); // POL-DATA-007, NFR-SEC-003 (#326)
    }

    @Test
    void 보낸_칸만_고치고_바뀌지_않은_칸은_이력에_넣지_않는다() {
        service.edit(15, body("{ \"memo\": \"기침\", \"broughtByPhone\": \"01000000001\" }"), DESK);

        assertThat(visits.updates.get(15L)).isEqualTo(Arrays.asList("기침", "01000000001", 3L));
        verify(jdbc).update(contains("'RECORD_EDIT'"), eq("VISIT"), eq("15"), eq("{\"broughtByPhone\":null}"),
                eq("{\"broughtByPhone\":\"0001\"}"), eq(3L));
    }

    @Test
    void 바뀐_칸이_없으면_아무것도_쓰지_않는다() {
        VisitEditService.Response r = service.edit(15, body("{ \"memo\": \" 기침 \" }"), DESK);

        assertThat(r.edited()).isFalse();
        assertThat(visits.updates).isEmpty();
        verifyNoInteractions(jdbc);
    }

    @Test
    void 다른_직원의_기록은_403_EDIT_NOT_ALLOWED() {
        assertRejected(15, OTHER_DESK, ErrorCode.EDIT_NOT_ALLOWED);
    }

    @Test
    void 지난_날의_기록은_자정이_막_지났어도_403_EDIT_NOT_ALLOWED() {
        assertRejected(16, DESK, ErrorCode.EDIT_NOT_ALLOWED);
    }

    @Test
    void 미용사는_본인이_오늘_남긴_미용_기록만_고친다() {
        service.edit(17, body("{ \"memo\": \"부분 미용\" }"), GROOMER);
        assertThat(visits.updates.get(17L)).isEqualTo(Arrays.asList("부분 미용", null, 4L));
    }

    @Test
    void 미용사가_접종_기록을_고치려_하면_403_FORBIDDEN() {
        assertRejected(15, new CurrentStaff(3L, Role.GROOMER), ErrorCode.FORBIDDEN);
    }

    @Test
    void 없는_기록은_404() {
        assertRejected(99, DESK, ErrorCode.NOT_FOUND);
    }

    @Test
    void 날짜_종류_같은_다른_칸을_보내거나_값이_틀리면_400() {
        for (String json : new String[] {"{ \"visitDate\": \"2026-11-20\" }", "{ \"serviceType\": \"GROOMING\" }",
                "{ \"memo\": 3 }", "{ \"broughtByPhone\": \"010-12\" }",
                "{ \"memo\": \"" + "가".repeat(201) + "\" }", "[]"}) {
            assertThatThrownBy(() -> service.edit(15, body(json), DESK)).isInstanceOfSatisfying(ApiException.class,
                    e -> assertThat(e.code()).isEqualTo(ErrorCode.VALIDATION_FAILED));
        }
        assertThat(visits.updates).isEmpty();
    }

    @Test
    void 메모와_번호를_비우면_null로_고친다() {
        visits.editTargets.put(18L, new VisitRepository.EditTarget(18, ServiceType.GROOMING, "전체", "01000000001", 3L,
                TODAY_0001, true));
        VisitEditService.Response r = service.edit(18, body("{ \"memo\": \"\", \"broughtByPhone\": null }"), DESK);

        assertThat(r.edited()).isTrue();
        assertThat(visits.updates.get(18L)).isEqualTo(Arrays.asList(null, null, 3L));
    }
}
