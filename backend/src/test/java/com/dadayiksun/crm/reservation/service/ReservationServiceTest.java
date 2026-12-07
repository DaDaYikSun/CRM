package com.dadayiksun.crm.reservation.service;

import com.dadayiksun.crm.reservation.domain.ReservationStatus;
import com.dadayiksun.crm.visit.domain.ServiceType;
import com.dadayiksun.crm.customer.domain.PetStatus;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.reservation.domain.ReservationRules.Booked;
import com.dadayiksun.crm.reservation.domain.ReservationSettings;
import com.dadayiksun.crm.reservation.repository.ReservationRepository;
import com.dadayiksun.crm.reservation.service.ReservationCommands.Draft;

/** 예약 만들기 · 고치기 · 취소 (#431). 지금은 2026-12-03 (목) 09:00 한국 시간 */
class ReservationServiceTest {

    private static final LocalDate FRI = LocalDate.of(2026, 12, 4);
    private final ReservationRepository repo = mock(ReservationRepository.class);
    private final ReservationSettingsReader settings = mock(ReservationSettingsReader.class);
    private final KstClock clock = new KstClock(Clock.fixed(Instant.parse("2026-12-03T00:00:00Z"), ZoneId.of("UTC")));
    private final java.util.List<Object> published = new java.util.ArrayList<>();
    private final ReservationService service = new ReservationService(repo, settings, clock, published::add);

    @BeforeEach
    void setUp() {
        when(settings.read()).thenReturn(new ReservationSettings(LocalTime.of(10, 0), LocalTime.of(19, 0),
                Set.of(DayOfWeek.SUNDAY), 30, Map.of("SHORT", 60, "MEDIUM", 60, "LONG", 120, "CURLY", 120), 2));
        when(repo.pet(12L)).thenReturn(Optional.of(new ReservationRepository.PetInfo(7L, PetStatus.ACTIVE, "LONG")));
        when(repo.allSelectableVaccineTypes(anyCollection())).thenReturn(true);
        when(repo.isActiveGroomer(5L)).thenReturn(true);
        when(repo.lockBookedOn(any())).thenReturn(List.of());
        when(repo.insert(any())).thenReturn(31L);
        when(repo.petIdOf(org.mockito.ArgumentMatchers.anyLong())).thenReturn(Optional.of(12L));
    }

    private static Draft grooming(String start, Long groomer) {
        return new Draft(12L, "GROOMING", List.of(), FRI, LocalTime.parse(start), groomer, " 엉킴 ");
    }

    @Test
    void 미용은_털_유형으로_끝_시각을_정하고_보호자를_복사해_저장한다() {
        ReservationCommands.Created created = service.create(grooming("11:00", 5L), 900L, 3L);

        assertThat(created.endTime()).isEqualTo(LocalTime.of(13, 0)); // 장모 120분
        ArgumentCaptor<ReservationRepository.NewRow> row = ArgumentCaptor.forClass(ReservationRepository.NewRow.class);
        verify(repo).insert(row.capture());
        assertThat(row.getValue()).isEqualTo(new ReservationRepository.NewRow(12L, 7L, "GROOMING", FRI,
                LocalTime.of(11, 0), LocalTime.of(13, 0), 5L, "엉킴", 900L, 3L));
        verify(repo, never()).replaceVaccineTypes(anyLong(), anyCollection());
    }

    @Test
    void 접종은_종류를_함께_저장하고_담당_미용사를_받지_않는다() {
        service.create(new Draft(12L, "VACCINE", List.of(1L, 4L), FRI, LocalTime.of(10, 30), null, null), null, 3L);
        verify(repo).replaceVaccineTypes(31L, List.of(1L, 4L));

        assertThatThrownBy(() -> service.create(new Draft(12L, "VACCINE", List.of(1L), FRI, LocalTime.of(10, 30), 5L,
                null), null, 3L)).satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo(ErrorCode.VALIDATION_FAILED));
        assertThatThrownBy(() -> service.create(new Draft(12L, "VACCINE", List.of(), FRI, LocalTime.of(10, 30), null,
                null), null, 3L)).satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo(ErrorCode.VALIDATION_FAILED));
    }

    @Test
    void 영업시간_밖이면_RESERVATION_OUT_OF_HOURS이고_저장하지_않는다() {
        // 장모 120분이라 17:30 시작은 19:30에 끝나 닫는 시각을 넘는다
        assertThatThrownBy(() -> service.create(grooming("17:30", 5L), null, 3L))
                .satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo(ErrorCode.RESERVATION_OUT_OF_HOURS));
        verify(repo, never()).insert(any());
    }

    @Test
    void 같은_미용사와_겹치면_RESERVATION_CONFLICT() {
        when(repo.lockBookedOn(FRI)).thenReturn(List.of(new Booked(1, ServiceType.GROOMING, LocalTime.of(12, 0),
                LocalTime.of(13, 0), 5L)));
        assertThatThrownBy(() -> service.create(grooming("11:00", 5L), null, 3L))
                .satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo(ErrorCode.RESERVATION_CONFLICT));
        verify(repo, never()).insert(any());
    }

    @Test
    void 무지개다리_아이는_PET_RAINBOW() {
        when(repo.pet(12L)).thenReturn(Optional.of(new ReservationRepository.PetInfo(7L, PetStatus.RAINBOW, "LONG")));
        assertThatThrownBy(() -> service.create(grooming("11:00", null), null, 3L))
                .satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo(ErrorCode.PET_RAINBOW));
    }

    @Test
    void 취소는_예약_날짜가_오늘이면_당일_취소이고_예약됨이_아니면_409() {
        when(repo.lockById(41L)).thenReturn(Optional.of(new ReservationRepository.Current(41L, 12L, ServiceType.GROOMING,
                LocalDate.of(2026, 12, 3), LocalTime.of(15, 0), LocalTime.of(16, 0), null, ReservationStatus.BOOKED)));
        when(repo.lockById(42L)).thenReturn(Optional.of(new ReservationRepository.Current(42L, 12L, ServiceType.GROOMING, FRI,
                LocalTime.of(15, 0), LocalTime.of(16, 0), null, ReservationStatus.BOOKED)));
        when(repo.lockById(43L)).thenReturn(Optional.of(new ReservationRepository.Current(43L, 12L, ServiceType.GROOMING, FRI,
                LocalTime.of(15, 0), LocalTime.of(16, 0), null, ReservationStatus.VISITED)));

        assertThat(service.cancel(41L, 3L)).isEqualTo("CANCELED_SAME_DAY");
        assertThat(service.cancel(42L, 3L)).isEqualTo("CANCELED");
        verify(repo).cancel(eq(42L), eq(ReservationStatus.CANCELED), any(), eq(3L));
        assertThatThrownBy(() -> service.cancel(43L, 3L))
                .satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo(ErrorCode.RESERVATION_NOT_BOOKED));
    }

    @Test
    void 취소는_아이_행부터_잠그고_다른_예약에_없는_접종_종류를_담아_취소_이벤트를_낸다_634() {
        LocalDate today = LocalDate.of(2026, 12, 3);
        when(repo.lockById(44L)).thenReturn(Optional.of(new ReservationRepository.Current(44L, 12L, ServiceType.VACCINE, FRI,
                LocalTime.of(10, 0), LocalTime.of(10, 30), null, ReservationStatus.BOOKED)));
        when(repo.vaccineTypes(List.of(44L))).thenReturn(List.of(new ReservationRepository.VaccineTypeName(44L, 1L, "종합백신"),
                new ReservationRepository.VaccineTypeName(44L, 4L, "심장사상충")));
        when(repo.bookedVaccineTypesFrom(12L, today, 44L)).thenReturn(Set.of(4L, 9L));

        assertThat(service.cancel(44L, 3L)).isEqualTo("CANCELED");

        assertThat(published).containsExactly(new com.dadayiksun.crm.reservation.domain.ReservationCanceledEvent(
                44L, 12L, ServiceType.VACCINE, List.of(1L, 4L), false, List.of(4L)));
        org.mockito.InOrder order = org.mockito.Mockito.inOrder(repo);
        order.verify(repo).pet(12L);
        order.verify(repo).lockById(44L);
        order.verify(repo).cancel(eq(44L), eq(ReservationStatus.CANCELED), any(), eq(3L));
    }

    @Test
    void 취소_리스너에서_잠금이_실패하면_예약_충돌_409로_알린다_634() {
        // 같은 집 일괄 연락 저장과 겹쳐 리스너가 주기 행에서 교착하면 500이 아니라 다시 시도할 수 있는 충돌 (PR #652 CodeRabbit 리뷰)
        ReservationService locked = new ReservationService(repo, settings, clock, e -> {
            throw new org.springframework.dao.CannotAcquireLockException("deadlock");
        });
        when(repo.lockById(48L)).thenReturn(Optional.of(new ReservationRepository.Current(48L, 12L, ServiceType.GROOMING, FRI,
                LocalTime.of(15, 0), LocalTime.of(16, 0), null, ReservationStatus.BOOKED)));

        assertThatThrownBy(() -> locked.cancel(48L, 3L))
                .satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo(ErrorCode.RESERVATION_CONFLICT));
    }

    @Test
    void 미용_취소는_다른_미용_예약이_있으면_이벤트에_알리고_예약됨이_아니면_이벤트를_내지_않는다_634() {
        LocalDate today = LocalDate.of(2026, 12, 3);
        when(repo.lockById(45L)).thenReturn(Optional.of(new ReservationRepository.Current(45L, 12L, ServiceType.GROOMING, FRI,
                LocalTime.of(15, 0), LocalTime.of(16, 0), null, ReservationStatus.BOOKED)));
        when(repo.hasOtherBooked(12L, ServiceType.GROOMING, today, 45L)).thenReturn(true);

        service.cancel(45L, 3L);
        assertThat(published).singleElement().satisfies(e -> assertThat(
                ((com.dadayiksun.crm.reservation.domain.ReservationCanceledEvent) e).stillBooked()).isTrue());

        published.clear();
        when(repo.lockById(46L)).thenReturn(Optional.of(new ReservationRepository.Current(46L, 12L, ServiceType.GROOMING, FRI,
                LocalTime.of(15, 0), LocalTime.of(16, 0), null, ReservationStatus.NO_SHOW)));
        assertThatThrownBy(() -> service.cancel(46L, 3L)).isInstanceOf(ApiException.class);
        assertThat(published).isEmpty();
    }

    @Test
    void 고치기는_자기_자신과는_겹치지_않고_끝_시각을_다시_계산한다() {
        when(repo.lockById(41L)).thenReturn(Optional.of(new ReservationRepository.Current(41L, 12L, ServiceType.GROOMING, FRI,
                LocalTime.of(11, 0), LocalTime.of(13, 0), 5L, ReservationStatus.BOOKED)));
        when(repo.lockBookedOn(FRI)).thenReturn(List.of(new Booked(41, ServiceType.GROOMING, LocalTime.of(11, 0),
                LocalTime.of(13, 0), 5L)));

        LocalTime end = service.update(41L, grooming("12:00", 5L), 3L);

        assertThat(end).isEqualTo(LocalTime.of(14, 0));
        verify(repo).updateTime(41L, FRI, LocalTime.of(12, 0), LocalTime.of(14, 0), 5L, "엉킴", 3L);
    }

    @Test
    void 고치기는_지금_담당이_비활성이어도_그대로_두면_저장하고_다른_비활성_미용사로는_못_바꾼다_633() {
        // 8 · 9는 비활성 미용사 (isActiveGroomer는 5만 true)
        when(repo.lockById(47L)).thenReturn(Optional.of(new ReservationRepository.Current(47L, 12L, ServiceType.GROOMING, FRI,
                LocalTime.of(11, 0), LocalTime.of(13, 0), 8L, ReservationStatus.BOOKED)));
        when(repo.lockBookedOn(FRI)).thenReturn(List.of(new Booked(47, ServiceType.GROOMING, LocalTime.of(11, 0),
                LocalTime.of(13, 0), 8L)));

        assertThat(service.update(47L, grooming("11:00", 8L), 3L)).isEqualTo(LocalTime.of(13, 0));
        verify(repo).updateTime(47L, FRI, LocalTime.of(11, 0), LocalTime.of(13, 0), 8L, "엉킴", 3L);

        assertThatThrownBy(() -> service.update(47L, grooming("11:00", 9L), 3L))
                .satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo(ErrorCode.VALIDATION_FAILED));
        // 시각을 옮기면 담당이 그대로여도 활성인지 다시 본다: 비활성 미용사가 새 자리를 차지하지 않게 (PR #654 리뷰)
        assertThatThrownBy(() -> service.update(47L, grooming("12:00", 8L), 3L))
                .satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo(ErrorCode.VALIDATION_FAILED));
    }

    @Test
    void 노쇼는_예약됨만_표시하고_예약한_접종_종류를_담아_이벤트를_내고_다음_날을_돌려준다() {
        LocalDate today = LocalDate.of(2026, 12, 3);
        // 지금 09:00, 08:00 예약이라 시작 + 30분(08:30)이 지났다
        when(repo.lockById(51L)).thenReturn(Optional.of(new ReservationRepository.Current(51L, 12L, ServiceType.VACCINE, today,
                LocalTime.of(8, 0), LocalTime.of(8, 30), null, ReservationStatus.BOOKED)));
        when(repo.vaccineTypes(List.of(51L))).thenReturn(List.of(new ReservationRepository.VaccineTypeName(51L, 1L, "종합백신"),
                new ReservationRepository.VaccineTypeName(51L, 4L, "심장사상충")));

        assertThat(service.markNoShow(51L, 3L)).isEqualTo(LocalDate.of(2026, 12, 4)); // 오늘(12/3) + 1
        verify(repo).markNoShow(eq(51L), any(), eq(3L));
        assertThat(published).containsExactly(new com.dadayiksun.crm.reservation.domain.ReservationNoShowMarkedEvent(
                51L, 12L, ServiceType.VACCINE, List.of(1L, 4L), LocalDate.of(2026, 12, 3), false, List.of()));

        when(repo.lockById(52L)).thenReturn(Optional.of(new ReservationRepository.Current(52L, 12L, ServiceType.VACCINE, FRI,
                LocalTime.of(10, 0), LocalTime.of(10, 30), null, ReservationStatus.CANCELED)));
        assertThatThrownBy(() -> service.markNoShow(52L, 3L))
                .satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo(ErrorCode.RESERVATION_NOT_BOOKED));
    }

    @Test
    void 시작_30분이_지나기_전에는_노쇼로_표시할_수_없다() {
        // 지금 09:00, 08:40 예약은 09:10이 되어야 노쇼 (POL-RSV-010, PR #461 CodeRabbit 리뷰)
        when(repo.lockById(55L)).thenReturn(Optional.of(new ReservationRepository.Current(55L, 12L, ServiceType.GROOMING,
                LocalDate.of(2026, 12, 3), LocalTime.of(8, 40), LocalTime.of(9, 40), 5L, ReservationStatus.BOOKED)));
        assertThatThrownBy(() -> service.markNoShow(55L, 3L))
                .satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo(ErrorCode.VALIDATION_FAILED))
                // 정책 4-2 '노쇼를 너무 일찍 표시' 그대로 (#507)
                .hasMessage("예약 시작 30분이 지나야 노쇼로 표시할 수 있습니다.");
    }

    @Test
    void 접종은_종류마다_다시_잡혔는지_보고_모두_잡혔으면_다음_연락일이_없다() {
        LocalDate today = LocalDate.of(2026, 12, 3);
        when(repo.lockById(56L)).thenReturn(Optional.of(new ReservationRepository.Current(56L, 12L, ServiceType.VACCINE, today,
                LocalTime.of(8, 0), LocalTime.of(8, 30), null, ReservationStatus.BOOKED)));
        when(repo.vaccineTypes(List.of(56L))).thenReturn(List.of(new ReservationRepository.VaccineTypeName(56L, 1L, "종합백신"),
                new ReservationRepository.VaccineTypeName(56L, 4L, "심장사상충")));
        when(repo.bookedVaccineTypesFrom(12L, today, 56L)).thenReturn(Set.of(4L, 9L));

        assertThat(service.markNoShow(56L, 3L)).isEqualTo(today.plusDays(1)); // 1은 아직 안 잡힘
        assertThat(((com.dadayiksun.crm.reservation.domain.ReservationNoShowMarkedEvent) published.get(0))
                .rebookedVaccineTypeIds()).containsExactly(4L);

        published.clear();
        when(repo.bookedVaccineTypesFrom(12L, today, 56L)).thenReturn(Set.of(1L, 4L));
        assertThat(service.markNoShow(56L, 3L)).isNull();
    }

    @Test
    void 날짜가_아직_안_된_예약은_노쇼로_표시할_수_없다() {
        // 12/3에 12/4 예약 노쇼: 실수로 누르면 주기가 다음 날 오늘 탭에 오르고 노쇼 지표가 섞인다 (PR #461 신아림 리뷰)
        when(repo.lockById(53L)).thenReturn(Optional.of(new ReservationRepository.Current(53L, 12L, ServiceType.GROOMING, FRI,
                LocalTime.of(10, 0), LocalTime.of(11, 0), 5L, ReservationStatus.BOOKED)));
        assertThatThrownBy(() -> service.markNoShow(53L, 3L))
                .satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo(ErrorCode.VALIDATION_FAILED));
        org.mockito.Mockito.verify(repo, org.mockito.Mockito.never()).markNoShow(org.mockito.ArgumentMatchers.anyLong(),
                any(), org.mockito.ArgumentMatchers.anyLong());
    }

    @Test
    void 같은_서비스로_다시_잡힌_예약이_있으면_노쇼_이벤트에_알리고_아이_행부터_잠근다() {
        LocalDate today = LocalDate.of(2026, 12, 3);
        when(repo.lockById(54L)).thenReturn(Optional.of(new ReservationRepository.Current(54L, 12L, ServiceType.GROOMING, today,
                LocalTime.of(8, 0), LocalTime.of(9, 0), 5L, ReservationStatus.BOOKED)));
        when(repo.hasOtherBooked(12L, ServiceType.GROOMING, today, 54L)).thenReturn(true);

        // 다시 올리는 주기가 없으니 다음 연락일은 없다 (PR #461 · #481 리뷰)
        assertThat(service.markNoShow(54L, 3L)).isNull();

        assertThat(published).singleElement().satisfies(e -> assertThat(
                ((com.dadayiksun.crm.reservation.domain.ReservationNoShowMarkedEvent) e).stillBooked()).isTrue());
        org.mockito.InOrder order = org.mockito.Mockito.inOrder(repo);
        order.verify(repo).pet(12L);
        order.verify(repo).lockById(54L);
    }

    @Test
    void 예약_탭에서_잡으면_예약_이벤트를_내고_연락_패널에서_잡으면_내지_않는다() {
        // 예약 탭: 주기를 '예약함'으로 돌리게 contact에 알린다 (PR #461 신아림 리뷰). 연락 패널: 연락 저장이 이미 한다
        service.create(grooming("11:00", 5L), null, 3L);
        assertThat(published).singleElement()
                .isInstanceOf(com.dadayiksun.crm.reservation.domain.ReservationBookedEvent.class);
        published.clear();
        service.create(grooming("15:00", 5L), 77L, 3L);
        assertThat(published).isEmpty();
    }

    @Test
    void 메모만_고치면_저장된_끝_시각을_두고_설정이_바뀌어도_그대로() {
        // 저장 때 60분(11:00~12:00)이었고 지금 설정(장모)은 120분
        when(repo.lockById(44L)).thenReturn(Optional.of(new ReservationRepository.Current(44L, 12L, ServiceType.GROOMING, FRI,
                LocalTime.of(11, 0), LocalTime.of(12, 0), 5L, ReservationStatus.BOOKED)));

        LocalTime end = service.update(44L, grooming("11:00", 5L), 3L);

        assertThat(end).isEqualTo(LocalTime.of(12, 0));
        verify(repo).updateTime(44L, FRI, LocalTime.of(11, 0), LocalTime.of(12, 0), 5L, "엉킴", 3L);
        // 차지한 자리(시간 · 담당 미용사)가 그대로라 정원을 줄였어도 겹침을 다시 보지 않는다 (POL-RSV-006)
        verify(repo, org.mockito.Mockito.never()).lockBookedOn(any());
    }

    @Test
    void 만들기와_고치기는_설정_행_아이_행_순서로_잡는다() {
        // 순서가 다르면 만들기(아이 → 날짜 행)와 고치기(예약 행 → …)가 서로 기다려 교착한다 (PR #459 · #462 CodeRabbit 리뷰)
        when(repo.lockById(41L)).thenReturn(Optional.of(new ReservationRepository.Current(41L, 12L, ServiceType.GROOMING, FRI,
                LocalTime.of(11, 0), LocalTime.of(13, 0), 5L, ReservationStatus.BOOKED)));
        service.update(41L, grooming("12:00", 5L), 3L);
        service.create(grooming("15:00", 5L), null, 3L);
        // 고치기도 설정 → 아이 → 예약 행: 방문 기록(아이 → 예약)과 같은 순서 (PR #458 · #460 신아림 리뷰)
        org.mockito.InOrder order = org.mockito.Mockito.inOrder(repo);
        order.verify(repo).lockReservationWrites();
        order.verify(repo).pet(12L);
        order.verify(repo).lockById(41L);
        order.verify(repo).lockReservationWrites();
        order.verify(repo).pet(12L);
    }

    @Test
    void 같은_아이_같은_서비스는_시간이_겹칠_때만_겹침이고_하루_여러_건은_받는다() {
        when(repo.lockBookedOn(FRI)).thenReturn(List.of(new Booked(9, ServiceType.GROOMING, LocalTime.of(11, 30),
                LocalTime.of(12, 30), null, 12L), new Booked(10, ServiceType.GROOMING, LocalTime.of(15, 0),
                LocalTime.of(16, 0), null, 12L)));
        assertThatThrownBy(() -> service.create(grooming("11:00", 5L), null, 3L))
                .satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo(ErrorCode.RESERVATION_CONFLICT));
        assertThat(service.create(grooming("13:00", 5L), null, 3L).endTime()).isEqualTo(LocalTime.of(15, 0));
    }

    @Test
    void 같은_날_동시_저장이_교착으로_되돌려지면_500이_아니라_겹침() {
        when(repo.insert(any())).thenThrow(new org.springframework.dao.DeadlockLoserDataAccessException("deadlock", null));
        assertThatThrownBy(() -> service.create(grooming("11:00", 5L), null, 3L))
                .satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo(ErrorCode.RESERVATION_CONFLICT));
    }

    @Test
    void 쉬는_요일_설정을_읽는다() {
        assertThat(ReservationSettingsReader.closedDays("SUN")).containsExactly(DayOfWeek.SUNDAY);
        assertThat(ReservationSettingsReader.closedDays("SAT, SUN")).containsExactlyInAnyOrder(DayOfWeek.SATURDAY,
                DayOfWeek.SUNDAY);
        assertThat(ReservationSettingsReader.closedDays("")).isEmpty();
        assertThat(ReservationSettingsReader.closedDays(" sat ")).containsExactly(DayOfWeek.SATURDAY);
        // 세 글자와 똑같지 않으면 설정 실수로 알린다: "S"가 토요일로 잡히지 않는다
        assertThatThrownBy(() -> ReservationSettingsReader.closedDays("S")).isInstanceOf(IllegalStateException.class);
    }
}
