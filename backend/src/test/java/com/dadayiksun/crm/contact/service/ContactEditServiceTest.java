package com.dadayiksun.crm.contact.service;

import com.dadayiksun.crm.cycle.domain.Schedule;
import com.dadayiksun.crm.cycle.domain.ContactState;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.dadayiksun.crm.common.audit.RecordEditLogWriter;
import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.contact.repository.ContactEditRepository;
import com.dadayiksun.crm.cycle.service.ScheduleContactUpdater;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** 연락 기록 수정 (FR-COM-004, POL-DATA-006 · 007, API 설계 3-6, #178). 2026-11-25 00:05(한국 시간) 기준. */
class ContactEditServiceTest {

    private static final long DESK = 3L;
    private static final long OTHER = 5L;
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 25);
    private static final LocalDateTime TODAY_0001 = LocalDateTime.of(2026, 11, 25, 0, 1);
    private static final ObjectMapper JSON = new ObjectMapper();

    private FakeEdits contacts;
    private ScheduleContactUpdater schedules;
    private JdbcTemplate jdbc;
    private ContactEditService service;

    @BeforeEach
    void setUp() {
        contacts = new FakeEdits();
        schedules = mock(ScheduleContactUpdater.class);
        jdbc = mock(JdbcTemplate.class);
        KstClock clock = new KstClock(Clock.fixed(
                ZonedDateTime.of(2026, 11, 25, 0, 5, 0, 0, KstClock.ZONE).toInstant(), KstClock.ZONE));
        service = new ContactEditService(contacts, schedules, new RecordEditLogWriter(jdbc, JSON), clock);
        // 88: 데스크(3)가 오늘 남긴 전화 안 받음 (주기 101), 89: 오늘 예약함, 90: 어제 23:59 전화 안 받음, 91: 오늘 문자
        contacts.targets.put(88L, new ContactEditRepository.EditTarget(88, 101, "PHONE", "NO_ANSWER", "SELF", "부재",
                TODAY.plusDays(1), TODAY_0001, DESK, false));
        contacts.targets.put(89L, new ContactEditRepository.EditTarget(89, 102, "PHONE", "BOOKED", "SELF", null, null,
                TODAY_0001, DESK, false));
        contacts.targets.put(90L, new ContactEditRepository.EditTarget(90, 101, "PHONE", "NO_ANSWER", "SELF", null,
                TODAY, LocalDateTime.of(2026, 11, 24, 23, 59), DESK, false));
        contacts.targets.put(91L, new ContactEditRepository.EditTarget(91, 101, "SMS", null, null, null, null,
                TODAY_0001, DESK, false));
        contacts.states.put(101L, new ContactEditRepository.ScheduleState(Schedule.Status.OPEN, ContactState.NO_ANSWER, 1, true));
    }

    private static JsonNode body(String json) {
        try {
            return JSON.readTree(json);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private void assertCode(long id, String json, long staffId, ErrorCode code) {
        assertThatThrownBy(() -> service.edit(id, body(json), staffId))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo(code));
        assertThat(contacts.updates).isEmpty();
    }

    @Test
    void 오늘_내_기록의_메모_통화한_사람을_고치면_수정됨과_이력이_남는다() {
        ContactEditService.Response r = service.edit(88, body("{ \"memo\": \"부재, 저녁에 다시\", \"talkedWith\": \"FAMILY\" }"),
                DESK);

        assertThat(r.edited()).isTrue();
        assertThat(contacts.updates.get(88L)).isEqualTo(Arrays.asList("FAMILY", "부재, 저녁에 다시", TODAY.plusDays(1), DESK));
        verify(jdbc).update(contains("'RECORD_EDIT'"), eq("CONTACT_LOG"), eq("88"),
                eq("{\"memo\":\"부재\",\"talkedWith\":\"SELF\"}"),
                eq("{\"memo\":\"부재, 저녁에 다시\",\"talkedWith\":\"FAMILY\"}"), eq(DESK));
        verifyNoInteractions(schedules); // 다음 연락 예정일을 안 고쳤으면 주기는 그대로
    }

    @Test
    void 다음_연락_예정일을_고치면_그_주기의_다음_연락일도_cycle_인터페이스로_옮긴다() {
        service.edit(88, body("{ \"nextContactDate\": \"2026-11-27\" }"), DESK);

        assertThat(contacts.updates.get(88L).get(2)).isEqualTo(LocalDate.of(2026, 11, 27));
        verify(schedules).update(101L, ContactState.NO_ANSWER, 1, LocalDate.of(2026, 11, 27));
        verify(jdbc).update(contains("'RECORD_EDIT'"), eq("CONTACT_LOG"), eq("88"),
                eq("{\"nextContactDate\":\"2026-11-26\"}"), eq("{\"nextContactDate\":\"2026-11-27\"}"), eq(DESK));
    }

    @Test
    void 그_뒤에_다른_결과를_남긴_주기는_다음_연락일을_옮기지_않는다() {
        contacts.states.put(101L, new ContactEditRepository.ScheduleState(Schedule.Status.OPEN, ContactState.BOOKED, 0, false));
        service.edit(88, body("{ \"nextContactDate\": \"2026-11-27\" }"), DESK);

        assertThat(contacts.updates).containsKey(88L);
        verifyNoInteractions(schedules);
    }

    @Test
    void 다른_직원의_기록이나_지난_날의_기록은_403_EDIT_NOT_ALLOWED() {
        assertCode(88, "{ \"memo\": \"x\" }", OTHER, ErrorCode.EDIT_NOT_ALLOWED);
        assertCode(90, "{ \"memo\": \"x\" }", DESK, ErrorCode.EDIT_NOT_ALLOWED); // 자정 경계 (한국 시간)
        verifyNoInteractions(jdbc, schedules);
    }

    @Test
    void 없는_기록은_404() {
        assertCode(999, "{ \"memo\": \"x\" }", DESK, ErrorCode.NOT_FOUND);
    }

    @Test
    void 결과_방법을_보내거나_고칠_수_없는_칸이면_400() {
        assertCode(88, "{ \"result\": \"BOOKED\" }", DESK, ErrorCode.VALIDATION_FAILED);
        assertCode(88, "{ \"method\": \"SMS\" }", DESK, ErrorCode.VALIDATION_FAILED);
        assertCode(88, "{ \"talkedWith\": \"NEIGHBOR\" }", DESK, ErrorCode.VALIDATION_FAILED);
        assertCode(88, "{ \"nextContactDate\": \"2026-11-24\" }", DESK, ErrorCode.VALIDATION_FAILED); // 오늘보다 앞
        assertCode(88, "{ \"nextContactDate\": \"내일\" }", DESK, ErrorCode.VALIDATION_FAILED);
        assertCode(88, "{ \"nextContactDate\": null }", DESK, ErrorCode.VALIDATION_FAILED);
        assertCode(89, "{ \"nextContactDate\": \"2026-11-27\" }", DESK, ErrorCode.VALIDATION_FAILED); // 예약함 행
        assertCode(91, "{ \"talkedWith\": \"SELF\" }", DESK, ErrorCode.VALIDATION_FAILED); // 문자 행
        assertCode(88, "{ \"memo\": \"" + "가".repeat(201) + "\" }", DESK, ErrorCode.VALIDATION_FAILED);
        verifyNoInteractions(jdbc, schedules);
    }

    @Test
    void 문자_기록도_메모는_고친다() {
        service.edit(91, body("{ \"memo\": \"안내 문자\" }"), DESK);
        assertThat(contacts.updates.get(91L)).isEqualTo(Arrays.asList(null, "안내 문자", null, DESK));
    }

    @Test
    void 바뀐_칸이_없으면_아무것도_쓰지_않는다() {
        ContactEditService.Response r = service.edit(88, body("{ \"memo\": \"부재\", \"nextContactDate\": \"2026-11-26\" }"),
                DESK);
        assertThat(r.edited()).isFalse();
        assertThat(contacts.updates).isEmpty();
        verifyNoInteractions(jdbc, schedules);
    }

    static class FakeEdits implements ContactEditRepository {
        final Map<Long, EditTarget> targets = new HashMap<>();
        final Map<Long, ScheduleState> states = new HashMap<>();
        /** contactLogId → [talkedWith, memo, nextContactDate, staffId] */
        final Map<Long, List<Object>> updates = new HashMap<>();

        @Override
        public Optional<EditTarget> forEdit(long contactLogId) {
            return Optional.ofNullable(targets.get(contactLogId));
        }

        @Override
        public void updateEdited(long contactLogId, String talkedWith, String memo, LocalDate nextContactDate,
                                 long staffId) {
            updates.put(contactLogId, Arrays.asList(talkedWith, memo, nextContactDate, staffId));
        }

        @Override
        public Optional<ScheduleState> scheduleState(long scheduleId, long contactLogId) {
            return Optional.ofNullable(states.get(scheduleId));
        }
    }
}
