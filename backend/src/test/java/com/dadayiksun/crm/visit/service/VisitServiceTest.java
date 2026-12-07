package com.dadayiksun.crm.visit.service;

import com.dadayiksun.crm.customer.domain.PetStatus;
import com.dadayiksun.crm.visit.domain.ServiceType;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.dadayiksun.crm.auth.domain.CurrentStaff;
import com.dadayiksun.crm.auth.domain.Role;
import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.visit.domain.VisitRecordedEvent;
import com.dadayiksun.crm.visit.dto.RecordVisitRequest;
import com.dadayiksun.crm.visit.repository.VisitRepository;

/** 방문 기록 (FR-VIS-001 · 002, T3, POL-END-002, #148 결정). 2026-11-25 10시(한국 시간) 기준. */
class VisitServiceTest {

    private static final long PET = 12L;
    private static final long RAINBOW_PET = 13L;
    private static final long COMBO = 1L; // 종합백신
    private static final long HEARTWORM = 2L;
    private static final CurrentStaff DESK = new CurrentStaff(3L, Role.DESK);
    private static final CurrentStaff GROOMER = new CurrentStaff(4L, Role.GROOMER);
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 25);
    private static final LocalDate BIRTH = LocalDate.of(2024, 5, 10);

    private FakeVisits visits;
    private List<Object> events;
    private VisitService service;

    @BeforeEach
    void setUp() {
        visits = new FakeVisits();
        events = new ArrayList<>();
        KstClock clock = new KstClock(Clock.fixed(
                ZonedDateTime.of(2026, 11, 25, 10, 0, 0, 0, KstClock.ZONE).toInstant(), KstClock.ZONE));
        service = new VisitService(visits, events::add, clock);
    }

    private static RecordVisitRequest vaccine(Long typeId, LocalDate date) {
        return new RecordVisitRequest("VACCINE", typeId, date, null);
    }

    private static RecordVisitRequest grooming(LocalDate date, String memo) {
        return new RecordVisitRequest("GROOMING", null, date, memo);
    }

    private void assertValidation(RecordVisitRequest req, CurrentStaff staff, String field) {
        assertThatThrownBy(() -> service.record(PET, req, staff)).isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
            assertThat(e.fields()).extracting("field").contains(field);
        });
        assertThat(visits.rows).isEmpty();
        assertThat(events).isEmpty();
    }

    @Test
    void 접종을_저장하고_직원_시간을_서버가_붙이고_방문_기록됨_이벤트만_낸다() {
        long id = service.record(PET, vaccine(COMBO, LocalDate.of(2026, 11, 24)), DESK);

        VisitRepository.Row row = visits.rows.get(0);
        assertThat(row.serviceType()).isEqualTo(ServiceType.VACCINE);
        assertThat(row.vaccineTypeId()).isEqualTo(COMBO);
        assertThat(row.visitDate()).isEqualTo(LocalDate.of(2026, 11, 24));
        assertThat(row.createdBy()).isEqualTo(3L);
        assertThat(row.createdAt()).isEqualTo(LocalDateTime.of(2026, 11, 25, 10, 0));
        assertThat(events).containsExactly(new VisitRecordedEvent(id));
    }

    @Test
    void 날짜가_없으면_오늘_한국_시간() {
        service.record(PET, grooming(null, "  전체 미용  "), GROOMER);

        assertThat(visits.rows.get(0).visitDate()).isEqualTo(TODAY);
        assertThat(visits.rows.get(0).memo()).isEqualTo("전체 미용");
    }

    @Test
    void 같은_날_다른_접종_종류는_둘_다_저장된다() {
        service.record(PET, vaccine(COMBO, TODAY), DESK);
        service.record(PET, vaccine(HEARTWORM, TODAY), DESK);

        assertThat(visits.rows).hasSize(2);
    }

    @Test
    void 같은_요청_번호로_다시_오면_새로_저장하지_않고_저장된_방문을_돌려주고_이벤트도_다시_내지_않는다() {
        VisitService.Recorded first = service.record(PET, vaccine(COMBO, TODAY), DESK, "key-0001");
        events.clear();

        VisitService.Recorded again = service.record(PET, vaccine(COMBO, TODAY), DESK, "key-0001");

        assertThat(first.replayed()).isFalse();
        assertThat(again.replayed()).isTrue();
        assertThat(again.visitId()).isEqualTo(first.visitId());
        assertThat(visits.rows).hasSize(1);
        assertThat(events).isEmpty(); // 일정 · 예약 처리를 다시 돌리지 않는다 (POL-RSV-012)
    }

    @Test
    void 번호가_저장된_방문의_날짜를_안_보낸_재전송은_날짜를_맞추지_않는다() {
        service.record(PET, grooming(null, null), GROOMER, "key-0002");

        VisitService.Recorded again = service.record(PET, grooming(null, null), GROOMER, "key-0002");

        assertThat(again.replayed()).isTrue();
        assertThat(visits.rows).hasSize(1);
    }

    @Test
    void 같은_번호에_내용이_다르면_409로_거절하고_저장하지_않는다() {
        service.record(PET, grooming(TODAY, "처음 메모"), GROOMER, "key-0003");
        events.clear();

        assertThatThrownBy(() -> service.record(PET, grooming(TODAY, "고친 메모"), GROOMER, "key-0003"))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.IDEMPOTENCY_BODY_CHANGED));
        assertThat(visits.rows).hasSize(1);
        assertThat(events).isEmpty();
    }

    @Test
    void 같은_번호에_다른_아이가_오면_409() {
        service.record(PET, grooming(TODAY, null), GROOMER, "key-0004");

        assertThatThrownBy(() -> service.record(RAINBOW_PET, grooming(TODAY, null), GROOMER, "key-0004"))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.IDEMPOTENCY_BODY_CHANGED));
        assertThat(visits.rows).hasSize(1);
    }

    @Test
    void 번호가_다르면_내용이_같아도_같은_날_중복_막기_400이_그대로다() {
        service.record(PET, vaccine(COMBO, TODAY), DESK, "key-0005");

        assertThatThrownBy(() -> service.record(PET, vaccine(COMBO, TODAY), DESK, "key-0006"))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.fields()).extracting("field").containsExactly("visitDate"));
        assertThat(visits.rows).hasSize(1);
    }

    @Test
    void 번호가_없는_요청은_번호로_판정하지_않고_지금처럼_400() {
        service.record(PET, vaccine(COMBO, TODAY), DESK, null);

        assertThatThrownBy(() -> service.record(PET, vaccine(COMBO, TODAY), DESK, "  "))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.fields()).extracting("field").containsExactly("visitDate"));
        assertThat(visits.rows.get(0).requestKey()).isNull();
    }

    @Test
    void 번호는_형식만_본다_이상한_글자는_400() {
        assertThatThrownBy(() -> service.record(PET, vaccine(COMBO, TODAY), DESK, "bad key!"))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.fields()).extracting("field").containsExactly("idempotencyKey"));
        assertThat(visits.rows).isEmpty();
    }

    @Test
    void 미용사가_접종을_같은_번호로_다시_보내도_403이다() {
        service.record(PET, vaccine(COMBO, TODAY), DESK, "key-0007");

        assertThatThrownBy(() -> service.record(PET, vaccine(COMBO, TODAY), GROOMER, "key-0007"))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.FORBIDDEN));
    }

    @Test
    void 같은_아이_같은_날_같은_종류를_또_넣으면_400() {
        service.record(PET, vaccine(COMBO, TODAY), DESK);

        assertThatThrownBy(() -> service.record(PET, vaccine(COMBO, TODAY), DESK))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.fields()).extracting("field").containsExactly("visitDate"));
        assertThat(visits.rows).hasSize(1);
        assertThat(events).hasSize(1);
    }

    @Test
    void 미래_날짜는_400() {
        assertValidation(grooming(TODAY.plusDays(1), null), DESK, "visitDate");
    }

    @Test
    void 생년월일보다_이른_날짜는_400_접종_미용_모두() {
        assertValidation(vaccine(COMBO, BIRTH.minusDays(1)), DESK, "visitDate");
        assertValidation(grooming(BIRTH.minusDays(1), null), DESK, "visitDate");
        service.record(PET, vaccine(COMBO, BIRTH), DESK); // 생일 당일은 된다
        assertThat(visits.rows).hasSize(1);
    }

    @Test
    void 미용사의_접종은_아이가_없어도_403_권한_먼저() {
        assertThatThrownBy(() -> service.record(999L, vaccine(COMBO, TODAY), GROOMER))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.FORBIDDEN));
    }

    @Test
    void 접종_종류가_없거나_고를_수_없는_종류면_400() {
        assertValidation(vaccine(null, TODAY), DESK, "vaccineTypeId");
        assertValidation(vaccine(99L, TODAY), DESK, "vaccineTypeId");
    }

    @Test
    void 미용에_접종_종류를_보내면_400() {
        assertValidation(new RecordVisitRequest("GROOMING", COMBO, TODAY, null), DESK, "vaccineTypeId");
    }

    @Test
    void 메모는_200자까지() {
        assertValidation(grooming(TODAY, "가".repeat(201)), DESK, "memo");
        service.record(PET, grooming(TODAY, "가".repeat(200)), DESK);
        assertThat(visits.rows).hasSize(1);
    }

    @Test
    void 구분이_없거나_정해진_값이_아니면_400() {
        assertValidation(new RecordVisitRequest(null, null, TODAY, null), DESK, "serviceType");
        assertValidation(new RecordVisitRequest("BATH", null, TODAY, null), DESK, "serviceType");
    }

    @Test
    void 미용사가_접종을_보내면_403이고_미용은_저장된다() {
        assertThatThrownBy(() -> service.record(PET, vaccine(COMBO, TODAY), GROOMER))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.FORBIDDEN));
        assertThat(visits.rows).isEmpty();

        service.record(PET, grooming(TODAY, null), GROOMER);
        assertThat(visits.rows).hasSize(1);
    }

    @Test
    void 무지개다리_아이는_409() {
        assertThatThrownBy(() -> service.record(RAINBOW_PET, grooming(TODAY, null), DESK))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.PET_RAINBOW));
        assertThat(visits.rows).isEmpty();
        assertThat(events).isEmpty();
    }

    @Test
    void 없는_아이는_404() {
        assertThatThrownBy(() -> service.record(999L, grooming(TODAY, null), DESK))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.NOT_FOUND));
    }

    @Test
    void 타임라인_줄은_접종이면_종류_이름_미용이면_미용() {
        visits.lines.add(new VisitRepository.LineRow(1, ServiceType.VACCINE, "종합백신", TODAY, null, "데스크",
                LocalDateTime.of(2026, 11, 25, 9, 0), false, 3L, null));
        visits.lines.add(new VisitRepository.LineRow(2, ServiceType.GROOMING, null, TODAY, "전체", "미용사",
                LocalDateTime.of(2026, 11, 25, 9, 30), true, 4L, "01000000000"));

        assertThat(service.lines(PET, Set.of("VACCINE", "GROOMING")))
                .extracting(l -> l.summary()).containsExactly("종합백신", "미용");
    }

    @Test
    void 데려온_사람_번호는_숫자만_남겨_그_방문에만_저장한다() {
        service.record(PET, new RecordVisitRequest("GROOMING", null, TODAY, null, " 010-1234-0000 "), DESK);
        service.record(PET, new RecordVisitRequest("VACCINE", COMBO, TODAY, null, ""), DESK);

        assertThat(visits.rows).extracting(VisitRepository.Row::broughtByPhone).containsExactly("01012340000", null);
    }

    @Test
    void 데려온_사람_번호가_번호_모양이_아니면_400() {
        assertValidation(new RecordVisitRequest("GROOMING", null, TODAY, null, "010-12"), DESK, "broughtByPhone");
        assertValidation(new RecordVisitRequest("GROOMING", null, TODAY, null, "010-abcd-0000"), DESK, "broughtByPhone");
    }

    @Test
    void 타임라인_수정_버튼은_본인이_오늘_남긴_기록이고_역할이_쓸_수_있을_때만() {
        visits.lines.add(new VisitRepository.LineRow(1, ServiceType.VACCINE, "종합백신", TODAY, null, "데스크",
                LocalDateTime.of(2026, 11, 25, 9, 0), false, 3L, null)); // 데스크(3)가 오늘
        visits.lines.add(new VisitRepository.LineRow(2, ServiceType.GROOMING, null, TODAY, null, "미용사",
                LocalDateTime.of(2026, 11, 25, 0, 0), false, 4L, null)); // 미용사(4)가 오늘 0시
        visits.lines.add(new VisitRepository.LineRow(3, ServiceType.GROOMING, null, TODAY.minusDays(1), null, "미용사",
                LocalDateTime.of(2026, 11, 24, 23, 59), false, 4L, null)); // 미용사(4)가 어제 23:59 (자정 경계)

        Set<String> both = Set.of("VACCINE", "GROOMING");
        assertThat(service.lines(PET, both, DESK)).extracting(l -> l.editable()).containsExactly(true, false, false);
        assertThat(service.lines(PET, both, GROOMER)).extracting(l -> l.editable()).containsExactly(false, true, false);
        // 데스크가 남긴 접종이라도 지금 역할이 미용사면 못 고친다 (POL-ACC-011)
        assertThat(service.lines(PET, both, new CurrentStaff(3L, Role.GROOMER)))
                .extracting(l -> l.editable()).containsExactly(false, false, false);
        assertThat(service.lines(PET, both)).extracting(l -> l.editable()).containsOnly(false);
    }

    /** 아이 12(ACTIVE) · 13(RAINBOW), 둘 다 2024-05-10생. 고를 수 있는 접종 종류 1 · 2 */
    static class FakeVisits implements VisitRepository {
        final List<Row> rows = new ArrayList<>();
        final List<LineRow> lines = new ArrayList<>();
        private final Map<Long, Pet> pets = new HashMap<>(Map.of(PET, new Pet(PetStatus.ACTIVE, BIRTH),
                RAINBOW_PET, new Pet(PetStatus.RAINBOW, BIRTH)));

        @Override
        public Optional<Pet> pet(long petId) {
            return Optional.ofNullable(pets.get(petId));
        }

        @Override
        public boolean isSelectableVaccineType(long vaccineTypeId) {
            return vaccineTypeId == COMBO || vaccineTypeId == HEARTWORM;
        }

        @Override
        public boolean existsSameDay(long petId, ServiceType serviceType, Long vaccineTypeId, LocalDate visitDate) {
            return rows.stream().anyMatch(r -> r.petId() == petId && r.serviceType() == serviceType
                    && Objects.equals(r.vaccineTypeId(), vaccineTypeId) && r.visitDate().equals(visitDate));
        }

        @Override
        public Optional<Saved> findByRequestKey(String requestKey) {
            for (int i = 0; i < rows.size(); i++) {
                Row r = rows.get(i);
                if (requestKey.equals(r.requestKey())) {
                    return Optional.of(new Saved(500 + i + 1, r.petId(), r.serviceType(), r.vaccineTypeId(), r.visitDate(),
                            r.memo(), r.broughtByPhone()));
                }
            }
            return Optional.empty();
        }

        @Override
        public long insert(Row row) {
            rows.add(row);
            return 500 + rows.size();
        }

        @Override
        public List<LineRow> lines(long petId, Collection<String> serviceTypes) {
            return lines.stream().filter(l -> serviceTypes.contains(l.serviceType().name())).toList();
        }

        /** 고칠 방문 (#178) */
        final Map<Long, EditTarget> editTargets = new HashMap<>();
        /** updateEdited 호출: visitId → [memo, broughtByPhone, staffId] */
        final Map<Long, List<Object>> updates = new HashMap<>();

        @Override
        public Optional<EditTarget> forEdit(long visitId) {
            return Optional.ofNullable(editTargets.get(visitId));
        }

        @Override
        public void updateEdited(long visitId, String memo, String broughtByPhone, long staffId) {
            updates.put(visitId, java.util.Arrays.asList(memo, broughtByPhone, staffId));
        }
    }
}
