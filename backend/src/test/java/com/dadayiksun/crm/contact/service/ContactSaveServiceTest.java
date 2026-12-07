package com.dadayiksun.crm.contact.service;

import com.dadayiksun.crm.visit.domain.ServiceType;
import com.dadayiksun.crm.common.response.ErrorResponse;
import com.dadayiksun.crm.reservation.service.ReservationCommands;
import java.util.ArrayList;
import java.time.LocalTime;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.contact.ContactFakes;
import com.dadayiksun.crm.contact.domain.HouseholdRule;
import com.dadayiksun.crm.contact.dto.ContactPanelResponse;
import com.dadayiksun.crm.contact.dto.SaveContactRequest;
import com.dadayiksun.crm.contact.repository.ContactLogRepository.Row;
import com.dadayiksun.crm.contact.repository.ContactQuery.OpenSchedule;

/** 연락 결과 저장 (FR-CNT-002, POL-CNT-002 · 003, POL-TGT-006, API 설계 3-6). 2026-11-25 10시 기준. */
class ContactSaveServiceTest {

    private static final long GUARDIAN = 7L;
    private static final long STAFF = 3L;

    private ContactFakes.Query query;
    private ContactFakes.Logs logs;
    private ContactFakes.FollowUp followUp;
    private ContactSaveService service;
    /** 예약 주인 인터페이스 가짜: 부른 값만 남긴다 (#434) */
    private final List<Object[]> reserved = new ArrayList<>();
    /** 연락 행을 넣기 전에 아이 잠금을 불렀는지 (#638): 부를 때 이미 들어간 연락 행 수도 남긴다 */
    private final List<java.util.Collection<Long>> lockedPets = new ArrayList<>();
    private final List<Integer> rowsWhenLocked = new ArrayList<>();
    private final ReservationCommands reservations = new ReservationCommands() {
        @Override
        public void lockBeforeContact(java.util.Collection<Long> petIds) {
            lockedPets.add(List.copyOf(petIds));
            rowsWhenLocked.add(logs.rows.size());
        }

        @Override
        public ReservationCommands.Created create(ReservationCommands.Draft draft, Long contactLogId, long staffId) {
            reserved.add(new Object[] {draft, contactLogId, staffId});
            return new ReservationCommands.Created(500L + reserved.size(), draft.startTime().plusMinutes(30));
        }
    };

    @BeforeEach
    void setUp() {
        query = new ContactFakes.Query();
        logs = new ContactFakes.Logs();
        followUp = new ContactFakes.FollowUp();
        service = new ContactSaveService(query, logs, followUp, ContactFakes.clock(), reservations);
        // 아이 2마리 · 예정 3개 (보리 접종 2, 콩이 미용 1)
        query.open.addAll(List.of(new OpenSchedule(101, 12, GUARDIAN, true), new OpenSchedule(102, 12, GUARDIAN, true),
                new OpenSchedule(103, 13, GUARDIAN, true)));
    }

    @Test
    void 예약함에서_같은_아이_접종_두_항목은_예약_하나로_잡고_첫_연락_행을_잇는다() {
        query.open.clear();
        query.open.addAll(List.of(new OpenSchedule(101, 12, GUARDIAN, true, ServiceType.VACCINE, 1L),
                new OpenSchedule(102, 12, GUARDIAN, true, ServiceType.VACCINE, 4L)));
        SaveContactRequest req = new SaveContactRequest(GUARDIAN, "PHONE", "SELF", null, null,
                List.of(new SaveContactRequest.Item(101L, "BOOKED"), new SaveContactRequest.Item(102L, "BOOKED")), false,
                List.of(new SaveContactRequest.Reservation(12L, "VACCINE", List.of(101L, 102L), LocalDate.of(2026, 12, 9),
                        LocalTime.of(10, 30), 5L, null)));

        service.save(req, STAFF);

        assertThat(reserved).hasSize(1);
        ReservationCommands.Draft draft = (ReservationCommands.Draft) reserved.get(0)[0];
        assertThat(draft.vaccineTypeIds()).containsExactly(1L, 4L);
        assertThat(draft.groomerStaffId()).isNull(); // 접종이면 담당 미용사는 무시
        assertThat(reserved.get(0)[1]).isEqualTo(1001L); // 첫 항목(101)의 연락 행
        assertThat(reserved.get(0)[2]).isEqualTo(STAFF);
    }

    @Test
    void 잠금을_기다리는_사이_주기가_끝났으면_400이고_연락도_예약도_저장하지_않는다() {
        // 같은 아이의 방문 저장이 먼저 주기를 끝낸 경우 (PR #487 CodeRabbit 리뷰)
        query.open.clear();
        query.open.addAll(List.of(new OpenSchedule(101, 12, GUARDIAN, true, ServiceType.VACCINE, 1L),
                new OpenSchedule(102, 12, GUARDIAN, true, ServiceType.VACCINE, 4L)));
        query.closedAfterLock.add(102L);
        SaveContactRequest req = new SaveContactRequest(GUARDIAN, "PHONE", "SELF", null, null,
                List.of(new SaveContactRequest.Item(101L, "BOOKED"), new SaveContactRequest.Item(102L, "BOOKED")), false,
                List.of(new SaveContactRequest.Reservation(12L, "VACCINE", List.of(101L, 102L), LocalDate.of(2026, 12, 9),
                        LocalTime.of(10, 0), null, null)));

        assertThatThrownBy(() -> service.save(req, STAFF))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.fields())
                        .extracting(ErrorResponse.FieldError::field).containsExactly("items"));
        assertThat(logs.rows).isEmpty();
        assertThat(reserved).isEmpty();
    }

    @Test
    void 예약함이_아닌_항목으로_예약을_잡으면_400이고_연락도_저장하지_않는다() {
        query.open.clear();
        query.open.add(new OpenSchedule(103, 13, GUARDIAN, true, ServiceType.GROOMING, null));
        SaveContactRequest req = new SaveContactRequest(GUARDIAN, "PHONE", "SELF", null, null,
                List.of(new SaveContactRequest.Item(103L, "NO_ANSWER")), false,
                List.of(new SaveContactRequest.Reservation(13L, "GROOMING", List.of(103L), LocalDate.of(2026, 12, 9),
                        LocalTime.of(11, 0), null, null)));

        assertThatThrownBy(() -> service.save(req, STAFF))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.fields())
                        .extracting(ErrorResponse.FieldError::field).containsExactly("reservations[0].scheduleIds"));
        assertThat(logs.rows).isEmpty();
        assertThat(reserved).isEmpty();
    }

    private static SaveContactRequest request(String memo, LocalDate next, SaveContactRequest.Item... items) {
        return new SaveContactRequest(GUARDIAN, "PHONE", "SELF", memo, next, List.of(items), false);
    }

    private static SaveContactRequest.Item item(long scheduleId, String result) {
        return new SaveContactRequest.Item(scheduleId, result);
    }

    @Test
    void 예정_항목마다_한_행_같은_묶음으로_저장하고_직원_시간은_서버가_붙인다() {
        ContactSaveService.Saved res = service.save(request("광견병 같이", null,
                item(101, "BOOKED"), item(102, "BOOKED"), item(103, "REFUSED")), STAFF);

        assertThat(logs.rows).hasSize(3);
        assertThat(logs.rows).extracting(Row::groupId).containsOnly(res.contactGroupId());
        assertThat(logs.rows).extracting(Row::petId).containsExactly(12L, 12L, 13L);
        assertThat(logs.rows).extracting(Row::result).containsExactly("BOOKED", "BOOKED", "REFUSED");
        assertThat(logs.rows).extracting(Row::createdBy).containsOnly(STAFF);
        assertThat(logs.rows).extracting(Row::contactedAt).containsOnly(LocalDateTime.of(2026, 11, 25, 10, 0));
        assertThat(logs.rows).extracting(Row::memo).containsOnly("광견병 같이");
        assertThat(followUp.applied).containsExactly(res.contactGroupId());
        assertThat(res.followUp().closedScheduleIds()).isEmpty();
    }

    @Test
    void 전화_안_받음인데_다음_연락_예정일이_비면_내일로_채운다() {
        service.save(request(null, null, item(101, "NO_ANSWER"), item(103, "BOOKED")), STAFF);

        assertThat(logs.rows).extracting(Row::nextContactDate).containsExactly(LocalDate.of(2026, 11, 26), null);
    }

    @Test
    void 다음_연락_예정일을_넣었으면_그대로_쓴다() {
        service.save(request(null, LocalDate.of(2026, 11, 30), item(101, "NO_ANSWER")), STAFF);

        assertThat(logs.rows.get(0).nextContactDate()).isEqualTo(LocalDate.of(2026, 11, 30));
    }

    private void guardianSmsAgreed(boolean agreed) {
        query.guardian = new ContactPanelResponse.Guardian(GUARDIAN, "김보호", "01012345678", null, null, List.of(),
                null, agreed, "OK");
    }

    private static SaveContactRequest smsRequest() {
        return new SaveContactRequest(GUARDIAN, "SMS", null, null, null, List.of(item(101, "BOOKED")), false);
    }

    @Test
    void 수신_동의가_없으면_문자_연락은_409이고_저장하지_않는다() {
        guardianSmsAgreed(false);

        assertThatThrownBy(() -> service.save(smsRequest(), STAFF))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.SMS_NOT_AGREED));
        assertThat(logs.rows).isEmpty();
    }

    @Test
    void 수신_동의가_있으면_문자_연락을_저장한다() {
        guardianSmsAgreed(true);

        service.save(smsRequest(), STAFF);

        assertThat(logs.rows).extracting(Row::method).containsExactly("SMS");
    }

    @Test
    void 문자_연락은_통화한_사람을_보내도_null로_저장한다() {
        guardianSmsAgreed(true);
        household();

        service.save(new SaveContactRequest(GUARDIAN, "SMS", "SELF", null, null, List.of(item(101, "BOOKED")), true),
                STAFF);

        // 같은 집 일괄 적용으로 남는 행도 같다 (#361)
        assertThat(logs.rows).hasSizeGreaterThan(1);
        assertThat(logs.rows).extracting(Row::talkedWith).containsOnlyNulls();
    }

    @Test
    void 전화_연락은_통화한_사람을_그대로_저장한다() {
        household();

        service.save(householdRequest(true, item(101, "BOOKED")), STAFF);

        assertThat(logs.rows).extracting(Row::talkedWith).containsOnly("SELF");
    }

    @Test
    void 다음_연락_예정일은_전화_안_받음_행에만_남는다() {
        service.save(request(null, LocalDate.of(2026, 11, 30), item(101, "NO_ANSWER"), item(103, "BOOKED")), STAFF);

        assertThat(logs.rows).extracting(Row::nextContactDate).containsExactly(LocalDate.of(2026, 11, 30), null);
    }

    @Test
    void 다음_연락_예정일이_오늘보다_앞이면_400이고_저장하지_않는다() {
        assertThatThrownBy(() -> service.save(request(null, LocalDate.of(2026, 11, 24), item(101, "NO_ANSWER")), STAFF))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.fields()).extracting("field").containsExactly("nextContactDate"));
        assertThat(logs.rows).isEmpty();
    }

    @Test
    void 정해진_5가지_밖의_결과는_400이고_아무것도_저장하지_않는다() {
        assertThatThrownBy(() -> service.save(request(null, null, item(101, "LATER")), STAFF))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
                    assertThat(e.fields()).extracting("field").containsExactly("items[0].result");
                });
        assertThat(logs.rows).isEmpty();
        assertThat(followUp.applied).isEmpty();
    }

    @Test
    void 결과가_없으면_필수_항목_문구() {
        assertThatThrownBy(() -> service.save(request(null, null, item(101, null)), STAFF))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.getMessage()).isEqualTo("연락 결과을(를) 입력해 주세요."));
    }

    @Test
    void 다른_보호자의_예정이나_진행_중이_아닌_예정은_400() {
        query.open.add(new OpenSchedule(201, 30, 99L, true));

        assertThatThrownBy(() -> service.save(request(null, null, item(201, "BOOKED")), STAFF))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.VALIDATION_FAILED));
        assertThatThrownBy(() -> service.save(request(null, null, item(999, "BOOKED")), STAFF))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.VALIDATION_FAILED));
        assertThat(logs.rows).isEmpty();
    }

    @Test
    void 같은_예정을_두_번_넣으면_400() {
        assertThatThrownBy(() -> service.save(request(null, null, item(101, "BOOKED"), item(101, "REFUSED")), STAFF))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void 무지개다리_아이의_예정이면_409_PET_RAINBOW() {
        query.open.add(new OpenSchedule(104, 14, GUARDIAN, false));

        assertThatThrownBy(() -> service.save(request(null, null, item(104, "BOOKED")), STAFF))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.PET_RAINBOW));
        assertThat(logs.rows).isEmpty();
    }

    @Test
    void 메모는_200자까지() {
        service.save(request("가".repeat(200), null, item(101, "BOOKED")), STAFF);
        assertThatThrownBy(() -> service.save(request("가".repeat(201), null, item(101, "BOOKED")), STAFF))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.fields()).extracting("field").contains("memo"));
    }

    @Test
    void 메모_글자_수는_이모지도_한_글자로_센다() { // 예약 메모와 같은 codePointCount (#638)
        service.save(request("🐶".repeat(200), null, item(101, "BOOKED")), STAFF);
        assertThat(logs.rows).hasSize(1);
        assertThatThrownBy(() -> service.save(request("🐶".repeat(201), null, item(101, "BOOKED")), STAFF))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.fields()).extracting("field").contains("memo"));
    }

    @Test
    void 예약_없는_저장도_연락_행을_넣기_전에_아이를_잠근다() { // 아이 → 주기 순서, 교착 막기 (#638)
        List<Integer> rowsAtPetLock = new ArrayList<>();
        ContactFakes.Query recording = new ContactFakes.Query() {
            @Override
            public void lockPets(java.util.Collection<Long> petIds) {
                super.lockPets(petIds);
                rowsAtPetLock.add(logs.rows.size());
            }
        };
        recording.open.addAll(query.open);
        service = new ContactSaveService(recording, logs, followUp, ContactFakes.clock(), reservations);

        service.save(request(null, null, item(101, "NO_ANSWER"), item(103, "REFUSED")), STAFF);

        assertThat(recording.lockedPets).hasSize(1);
        assertThat(recording.lockedPets.get(0)).containsExactlyInAnyOrder(12L, 13L);
        assertThat(rowsAtPetLock).containsExactly(0);
        assertThat(lockedPets).isEmpty(); // 예약이 없으면 예약 설정 행 잠금(lockBeforeContact)은 걸지 않는다 (PR #648 리뷰)
    }

    @Test
    void 예약_없는_저장도_잠그는_사이_끝난_주기면_400이고_저장하지_않는다() { // #638
        query.closedAfterLock.add(101L);

        assertThatThrownBy(() -> service.save(request(null, null, item(101, "NO_ANSWER")), STAFF))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.fields())
                        .extracting(ErrorResponse.FieldError::field).containsExactly("items"));
        assertThat(logs.rows).isEmpty();
    }

    @Test
    void 연락_방법_통화한_사람도_정해진_값만() {
        SaveContactRequest bad = new SaveContactRequest(GUARDIAN, "KAKAO", "FRIEND", null, null,
                List.of(item(101, "BOOKED")), false);

        assertThatThrownBy(() -> service.save(bad, STAFF))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.fields()).extracting("field").contains("method", "talkedWith"));
    }

    // ── 같은 집 일괄 적용 (FR-CNT-006, POL-CNT-004, #179) ──

    /** 보리(12) · 콩이(13)는 패널 항목. 다른 아이: 14 활동, 15 무지개다리, 16 오늘까지 보류, 17 어제로 보류 끝남 */
    private void household() {
        query.household.addAll(List.of(
                new HouseholdRule.Schedule(101, 12, true, null), new HouseholdRule.Schedule(102, 12, true, null),
                new HouseholdRule.Schedule(103, 13, true, null), new HouseholdRule.Schedule(105, 12, true, null),
                new HouseholdRule.Schedule(201, 14, true, null), new HouseholdRule.Schedule(202, 15, false, null),
                new HouseholdRule.Schedule(203, 16, true, LocalDate.of(2026, 11, 25)),
                new HouseholdRule.Schedule(204, 17, true, LocalDate.of(2026, 11, 24))));
    }

    @Test
    void 같은_집_일괄_적용이면_형제_아이까지_먼저_잠근다() { // 형제 주기만 잠그면 형제 평범한 저장과 교착 (PR #648 리뷰)
        household();

        service.save(householdRequest(true, item(101, "BOOKED")), STAFF);

        assertThat(query.lockedPets).containsExactly(List.of(12L, 13L, 14L, 15L, 16L, 17L));
    }

    @Test
    void 일괄_적용_범위에_주기가_없는_형제는_잠그지도_연락을_넣지도_않는다() { // #657
        household();
        query.householdPets.addAll(List.of(13L, 14L)); // 12는 요청한 아이, 15~17은 이번 저장이 범위에서 못 본 형제

        service.save(householdRequest(true, item(101, "NO_ANSWER")), STAFF);

        assertThat(query.lockedPets).containsExactly(List.of(12L, 13L, 14L));
        // 잠그지 않은 아이(17)의 주기 204에는 연락 행을 넣지 않는다
        assertThat(logs.rows).extracting(Row::petId).containsExactly(12L, 13L, 14L);
    }

    private static SaveContactRequest householdRequest(Boolean apply, SaveContactRequest.Item... items) {
        return new SaveContactRequest(GUARDIAN, "PHONE", "SELF", "같이 안내", null, List.of(items), apply);
    }

    @Test
    void 일괄_적용을_켜면_같은_집_다른_아이의_진행_중_주기에도_같은_결과를_같은_묶음으로_남긴다() {
        household();

        ContactSaveService.Saved res = service.save(
                householdRequest(true, item(101, "NO_ANSWER"), item(103, "NO_ANSWER")), STAFF);

        // 입력에 있는 아이(12)의 다른 예정 105는 건드리지 않고, 무지개다리(15) · 보류 중(16)은 빠진다
        assertThat(logs.rows).extracting(Row::scheduleId).containsExactly(101L, 103L, 201L, 204L);
        assertThat(logs.rows).extracting(Row::petId).containsExactly(12L, 13L, 14L, 17L);
        assertThat(logs.rows).extracting(Row::groupId).containsOnly(res.contactGroupId());
        assertThat(logs.rows).extracting(Row::result).containsOnly("NO_ANSWER");
        assertThat(logs.rows).extracting(Row::nextContactDate).containsOnly(LocalDate.of(2026, 11, 26));
        assertThat(logs.rows).extracting(Row::memo).containsOnly("같이 안내");
        assertThat(logs.rows).extracting(Row::createdBy).containsOnly(STAFF);
        assertThat(followUp.applied).containsExactly(res.contactGroupId());
    }

    @Test
    void 일괄_적용은_기본_꺼짐이라_빠지거나_false면_입력_항목에만_남긴다() {
        household();

        service.save(householdRequest(null, item(101, "BOOKED")), STAFF);
        service.save(householdRequest(false, item(103, "BOOKED")), STAFF);

        assertThat(logs.rows).extracting(Row::scheduleId).containsExactly(101L, 103L);
    }

    @Test
    void 일괄_적용을_켰는데_항목마다_결과가_다르면_400이고_아무것도_저장하지_않는다() {
        household();

        assertThatThrownBy(() -> service.save(householdRequest(true, item(101, "BOOKED"), item(103, "REFUSED")), STAFF))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
                    assertThat(e.fields()).extracting("field").containsExactly("applyToHousehold");
                });
        assertThat(logs.rows).isEmpty();
        assertThat(followUp.applied).isEmpty();
    }

    @Test
    void 일괄_적용으로_남기는_행도_전화_안_받음이_아니면_다음_연락_예정일이_없다() {
        household();

        service.save(householdRequest(true, item(101, "BOOKED")), STAFF);

        // 입력에 없는 콩이(13)도 같은 집 다른 아이라 함께 남는다
        assertThat(logs.rows).extracting(Row::scheduleId).containsExactly(101L, 103L, 201L, 204L);
        assertThat(logs.rows).extracting(Row::result).containsOnly("BOOKED");
        assertThat(logs.rows).extracting(Row::nextContactDate).containsOnlyNulls();
    }
}
