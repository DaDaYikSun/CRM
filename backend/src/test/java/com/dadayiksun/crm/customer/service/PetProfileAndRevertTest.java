package com.dadayiksun.crm.customer.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.customer.domain.BirthDate;
import com.dadayiksun.crm.customer.domain.Pet;
import com.dadayiksun.crm.customer.domain.PetProfileChangedEvent;
import com.dadayiksun.crm.customer.domain.PetStatus;
import com.dadayiksun.crm.customer.dto.PetProfilePatch;
import com.dadayiksun.crm.customer.repository.PetRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.BooleanNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.NullNode;

/** 아이 프로필 수정과 무지개다리 되돌리기 (FR-CUS-008, POL-REG-004 · 009, POL-END-004). 오늘은 2026-11-26. */
class PetProfileAndRevertTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 26);

    private PetRepository repo;
    private SelectableOptionChecker options;
    private ChangeLogWriter log;
    private List<Object> events;
    private PetProfileService profile;
    private RainbowRevertService revert;
    private Map<Long, Pet> pets;
    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        repo = mock(PetRepository.class);
        options = mock(SelectableOptionChecker.class);
        log = mock(ChangeLogWriter.class);
        events = new ArrayList<>();
        KstClock clock = new KstClock(Clock.fixed(Instant.parse("2026-11-26T01:00:00Z"), ZoneOffset.UTC));
        jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject(any(String.class), eq(String.class), anyLong())).thenReturn("이름");
        profile = new PetProfileService(repo, options, jdbc, clock, events::add);
        revert = new RainbowRevertService(repo, log, clock, events::add);
        pets = new java.util.LinkedHashMap<>();
        when(options.isSelectableBreed(anyLong(), anyString())).thenReturn(true);
        when(options.isSelectableCoatType(anyLong())).thenReturn(true);
        when(repo.findById(anyLong())).thenAnswer(i -> Optional.ofNullable(pets.get(i.<Long>getArgument(0))));
        when(repo.findGuardianId(anyLong()))
                .thenAnswer(i -> pets.containsKey(i.<Long>getArgument(0)) ? Optional.of(7L) : Optional.empty());
        when(repo.lockByGuardianId(7L)).thenAnswer(i -> List.copyOf(pets.values()));
    }

    private Pet pet(long id, boolean rainbow, LocalDate holdUntil, Long holdBy) {
        Pet p = Pet.register(7L, "아이" + id, "DOG", null, 1L, 3L, new BirthDate(LocalDate.of(2023, 5, 2), true));
        ReflectionTestUtils.setField(p, "petId", id);
        if (rainbow) {
            ReflectionTestUtils.setField(p, "status", PetStatus.RAINBOW);
            ReflectionTestUtils.setField(p, "rainbowAt", LocalDateTime.of(2026, 11, 1, 10, 0));
        }
        p.holdContact(holdUntil, holdBy);
        pets.put(id, p);
        return p;
    }

    // ---- 프로필 수정 ----

    @Test
    void 추정_생년월일을_실제_날짜로_고치면_추정이_떨어지고_이벤트가_난다() {
        Pet p = pet(1, false, null, null);

        profile.update(1L, new PetProfilePatch(null, LocalDate.of(2023, 6, 1), null, null, null, null, null));

        assertThat(p.isBirthDateEstimated()).isFalse();
        assertThat(events).containsExactly(new PetProfileChangedEvent(1L));
    }

    @Test
    void 미래_생년월일은_400이고_오늘은_받는다() {
        Pet p = pet(1, false, null, null);

        assertThatThrownBy(() -> profile.update(1L, new PetProfilePatch(null, TODAY.plusDays(1), null, null, null, null, null)))
                .isInstanceOf(ApiException.class);
        assertThat(p.getBirthDate()).isEqualTo(LocalDate.of(2023, 5, 2));

        profile.update(1L, new PetProfilePatch(null, TODAY, null, null, null, null, null));
        assertThat(p.getBirthDate()).isEqualTo(TODAY);
    }

    @Test
    void 첫_방문일보다_늦은_생년월일은_생년월일_칸_400이고_아무것도_바뀌지_않는다() {
        Pet p = pet(1, false, null, null);
        when(jdbc.queryForObject(anyString(), eq(LocalDate.class), eq(1L))).thenReturn(LocalDate.of(2026, 3, 1));

        assertThatThrownBy(() -> profile.update(1L, new PetProfilePatch("보리", LocalDate.of(2026, 4, 1), null, null, null, null, null)))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
                    assertThat(e.fields()).extracting(f -> f.field()).containsExactly("birthDate");
                });
        assertThat(p.getBirthDate()).isEqualTo(LocalDate.of(2023, 5, 2));
        assertThat(p.getName()).isEqualTo("아이1");
        assertThat(events).isEmpty();

        profile.update(1L, new PetProfilePatch(null, LocalDate.of(2026, 3, 1), null, null, null, null, null));
        assertThat(p.getBirthDate()).isEqualTo(LocalDate.of(2026, 3, 1));
    }

    @Test
    void 같은_생년월일로_추정만_떼는_저장은_첫_방문일과_상관없이_된다() {
        Pet p = pet(1, false, null, null); // 추정 2023-05-02
        when(jdbc.queryForObject(anyString(), eq(LocalDate.class), eq(1L))).thenReturn(LocalDate.of(2023, 1, 1));

        profile.update(1L, new PetProfilePatch(null, LocalDate.of(2023, 5, 2), null, null, null, null, null));

        assertThat(p.isBirthDateEstimated()).isFalse();
    }

    @Test
    void 털_유형을_바꾸면_이벤트가_나고_이름과_체중만_바꾸면_이벤트가_없다() {
        Pet p = pet(1, false, null, null);

        profile.update(1L, new PetProfilePatch("보리", null, null, null, new BigDecimal("3.4"), null, null));
        assertThat(events).isEmpty();
        assertThat(p.getWeightKg()).isEqualByComparingTo("3.4");

        profile.update(1L, new PetProfilePatch(null, null, null, 4L, null, null, null));
        assertThat(p.getCoatTypeId()).isEqualTo(4L);
        assertThat(events).hasSize(1);
    }

    /** cycle은 JDBC로 읽어서 이벤트 전에 저장해 둬야 새 값으로 계산한다 (#235). mock이라 실제 SQL 순서는 실제 DB로 확인했다 */
    @Test
    void 생년월일이나_털_유형을_바꾸면_이벤트_전에_flush하고_이름과_체중만이면_flush도_이벤트도_없다() {
        pet(1, false, null, null);
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        PetProfileService service = new PetProfileService(repo, options, mock(JdbcTemplate.class),
                new KstClock(Clock.fixed(Instant.parse("2026-11-26T01:00:00Z"), ZoneOffset.UTC)), publisher);

        service.update(1L, new PetProfilePatch("보리", null, null, null, new BigDecimal("3.4"), null, null));
        verify(repo, never()).flush();
        verify(publisher, never()).publishEvent(any(Object.class));

        service.update(1L, new PetProfilePatch(null, LocalDate.of(2023, 6, 1), null, null, null, null, null));
        service.update(1L, new PetProfilePatch(null, null, null, 4L, null, null, null));
        InOrder order = inOrder(repo, publisher);
        order.verify(repo).flush();
        order.verify(publisher).publishEvent(new PetProfileChangedEvent(1L));
        order.verify(repo).flush();
        order.verify(publisher).publishEvent(new PetProfileChangedEvent(1L));
    }

    @Test
    void 빈_이름_잘못된_체중_고를_수_없는_털_유형은_거부() {
        Pet p = pet(1, false, null, null);
        when(options.isSelectableCoatType(9L)).thenReturn(false);

        assertThatThrownBy(() -> profile.update(1L, new PetProfilePatch(" ", null, null, null, null, null, null)))
                .hasMessage("아이 이름을(를) 입력해 주세요.");
        assertThatThrownBy(() -> profile.update(1L, new PetProfilePatch(null, null, null, null, new BigDecimal("0"), null, null)))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> profile.update(1L, new PetProfilePatch(null, null, null, null, new BigDecimal("3.45"), null, null)))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> profile.update(1L, new PetProfilePatch(null, null, null, 9L, null, null, null)))
                .isInstanceOf(ApiException.class);
        assertThat(p.getCoatTypeId()).isEqualTo(3L);
        assertThat(events).isEmpty();
    }

    @Test
    void 없는_아이는_404() {
        assertThatThrownBy(() -> profile.update(99L, new PetProfilePatch(null, null, null, null, null, null, null)))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.NOT_FOUND));
    }

    // ---- 선택 항목: 등록번호 · 펫보험 (#169, FR-CUS-004) ----

    private static PetProfilePatch optional(JsonNode registrationNo, JsonNode hasPetInsurance) {
        return new PetProfilePatch(null, null, null, null, null, registrationNo, hasPetInsurance);
    }

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

    @Test
    void 등록번호는_앞뒤_공백을_떼고_저장하고_null이나_빈_값이면_비운다() {
        Pet p = pet(1, false, null, null);

        var res = profile.update(1L, optional(JSON.textNode("  D-0001  "), null));
        assertThat(p.getRegistrationNo()).isEqualTo("D-0001");
        assertThat(res.pet().registrationNo()).isEqualTo("D-0001");

        profile.update(1L, optional(null, null));
        assertThat(p.getRegistrationNo()).isEqualTo("D-0001");

        profile.update(1L, optional(JSON.textNode("   "), null));
        assertThat(p.getRegistrationNo()).isNull();

        profile.update(1L, optional(JSON.textNode("D-0002"), null));
        profile.update(1L, optional(NullNode.getInstance(), null));
        assertThat(p.getRegistrationNo()).isNull();
    }

    @Test
    void 등록번호는_20자까지_넘거나_글자가_아니면_400이고_바뀌지_않는다() {
        Pet p = pet(1, false, null, null);

        profile.update(1L, optional(JSON.textNode("A".repeat(20)), null));
        assertThat(p.getRegistrationNo()).hasSize(20);

        assertThatThrownBy(() -> profile.update(1L, optional(JSON.textNode("B".repeat(21)), null)))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
                    assertThat(e.fields()).extracting("field").containsExactly("registrationNo");
                });
        assertThatThrownBy(() -> profile.update(1L, optional(JSON.numberNode(123), null)))
                .isInstanceOf(ApiException.class);
        assertThat(p.getRegistrationNo()).isEqualTo("A".repeat(20));
    }

    @Test
    void 펫보험은_true_false로_바꾸고_null이면_모름으로_칸이_없으면_그대로() {
        Pet p = pet(1, false, null, null);
        assertThat(p.getHasPetInsurance()).isNull();

        profile.update(1L, optional(null, BooleanNode.TRUE));
        assertThat(p.getHasPetInsurance()).isTrue();
        profile.update(1L, optional(null, null));
        assertThat(p.getHasPetInsurance()).isTrue();
        var res = profile.update(1L, optional(null, BooleanNode.FALSE));
        assertThat(p.getHasPetInsurance()).isFalse();
        assertThat(res.pet().hasPetInsurance()).isFalse();
        profile.update(1L, optional(null, NullNode.getInstance()));
        assertThat(p.getHasPetInsurance()).isNull();
    }

    @Test
    void 펫보험에_참거짓이_아닌_값은_400() {
        Pet p = pet(1, false, null, null);

        assertThatThrownBy(() -> profile.update(1L, optional(null, JSON.textNode("true"))))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.fields()).extracting("field").containsExactly("hasPetInsurance"));
        assertThatThrownBy(() -> profile.update(1L, optional(null, JSON.numberNode(1))))
                .isInstanceOf(ApiException.class);
        assertThat(p.getHasPetInsurance()).isNull();
    }

    @Test
    void 등록번호와_펫보험만_바꾸면_flush도_이벤트도_없다() {
        pet(1, false, null, null);
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        PetProfileService service = new PetProfileService(repo, options, mock(JdbcTemplate.class),
                new KstClock(Clock.fixed(Instant.parse("2026-11-26T01:00:00Z"), ZoneOffset.UTC)), publisher);

        service.update(1L, optional(JSON.textNode("D-1"), BooleanNode.TRUE));

        verify(repo, never()).flush();
        verify(publisher, never()).publishEvent(any(Object.class));
    }

    @Test
    void 응답의_사진_주소는_저장된_파일_이름으로_만든다() {
        Pet p = pet(1, false, null, null);
        assertThat(profile.update(1L, optional(null, null)).pet().photoUrl()).isNull();

        p.changePhoto("1-abc.png");
        assertThat(profile.update(1L, optional(null, null)).pet().photoUrl()).isEqualTo("/api/pets/1/photo?v=1-abc.png");
    }

    // ---- 되돌리기 ----

    @Test
    void 아이_하나가_무지개다리면_되돌리면_같은_집_보류가_풀린다() {
        Pet rainbow = pet(1, true, null, null);
        Pet sibling = pet(2, false, TODAY.plusDays(20), 1L);

        var result = revert.revert(1L);

        assertThat(result.releasedPetIds()).containsExactly(2L);
        assertThat(rainbow.isRainbow()).isFalse();
        assertThat(sibling.getContactHoldUntil()).isNull();
        verify(log).write("STATUS_CHANGE", "PET", 1L, Map.of("status", "RAINBOW"), Map.of("status", "ACTIVE"));
        assertThat(events).containsExactly(new PetProfileChangedEvent(1L));
    }

    @Test
    void 무지개다리_아이가_둘이면_남은_아이의_저장된_마감까지_보류가_남는다() {
        Pet a = pet(1, true, null, null);
        Pet b = pet(2, true, TODAY.plusDays(10), 1L);
        Pet c = pet(3, false, TODAY.plusDays(25), 1L);
        // 1번이 먼저, 2번이 나중에 무지개다리가 된 집: 3번 보류는 1번이 걸었고, 2번의 저장된 마감은 오늘 + 15일
        when(log.latestRainbowHoldUntil(2L)).thenReturn(Optional.of(TODAY.plusDays(15)));

        var result = revert.revert(1L);

        assertThat(result.releasedPetIds()).isEmpty();
        assertThat(c.getContactHoldUntil()).isEqualTo(TODAY.plusDays(15));
        assertThat(c.getContactHoldByPetId()).isEqualTo(2L);
        assertThat(a.getContactHoldUntil()).isEqualTo(TODAY.plusDays(15));
        assertThat(a.getContactHoldByPetId()).isEqualTo(2L);
        assertThat(b.getContactHoldUntil()).isNull();
        assertThat(b.isRainbow()).isTrue();
    }

    @Test
    void 남은_아이의_마감이_오늘이면_유지_어제면_이미_끝난_것() {
        pet(1, true, null, null);
        pet(2, true, null, null);
        Pet c = pet(3, false, TODAY.plusDays(5), 1L);
        when(log.latestRainbowHoldUntil(2L)).thenReturn(Optional.of(TODAY));
        revert.revert(1L);
        assertThat(c.getContactHoldUntil()).isEqualTo(TODAY);

        pets.clear();
        pet(1, true, null, null);
        pet(2, true, null, null);
        Pet d = pet(3, false, TODAY.plusDays(5), 1L);
        when(log.latestRainbowHoldUntil(2L)).thenReturn(Optional.of(TODAY.minusDays(1)));
        revert.revert(1L);
        assertThat(d.getContactHoldUntil()).isNull();
    }

    @Test
    void 이미_정상인_아이를_다시_되돌려도_이력과_이벤트가_늘지_않는다() {
        pet(1, false, null, null);

        assertThat(revert.revert(1L).releasedPetIds()).isEmpty();

        verify(log, never()).write(any(), any(), any(), any(), any());
        assertThat(events).isEmpty();
    }

    @Test
    void 없는_아이_되돌리기는_404() {
        assertThatThrownBy(() -> revert.revert(99L)).isInstanceOf(ApiException.class);
    }
}
