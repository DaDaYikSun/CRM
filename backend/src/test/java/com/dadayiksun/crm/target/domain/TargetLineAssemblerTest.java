package com.dadayiksun.crm.target.domain;

import static com.dadayiksun.crm.target.domain.TargetFixtures.TODAY;
import static com.dadayiksun.crm.target.domain.TargetFixtures.row;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.dadayiksun.crm.target.dto.TargetLineResponse;

/** 보호자 묶음 · 펼치기 · 정렬 (FR-TGT-002 확인 방법, POL-TGT-001 · 010 · 011). */
class TargetLineAssemblerTest {

    @Test
    void 같은_보호자의_아이_2마리는_한_줄로_묶인다() {
        List<TargetLineResponse> lines = TargetLineAssembler.assemble(List.of(
                row(1).pet(1, "보리").guardian(7, "김보호").due(TODAY.minusDays(2)).build(),
                row(2).pet(2, "콩이").guardian(7, "김보호").grooming().due(TODAY).build()));

        assertThat(lines).hasSize(1);
        assertThat(lines.get(0).pets()).extracting(TargetLineResponse.Pet::name).containsExactly("보리", "콩이");
    }

    @Test
    void 접종이_여럿이면_가장_가까운_하나만_보이고_나머지는_펼치기로() {
        List<TargetLineResponse> lines = TargetLineAssembler.assemble(List.of(
                row(1).vaccine("광견병", 4).due(TODAY).build(),
                row(2).vaccine("종합백신", 1).due(TODAY.minusDays(3)).build(),
                row(3).grooming().due(TODAY.minusDays(1)).build(),
                row(4).vaccine("심장사상충 예방약", 6).due(TODAY.minusDays(3)).build()));

        TargetLineResponse.Pet pet = lines.get(0).pets().get(0);
        // 같은 예정일이면 접종 종류 순서(sort_order)가 앞인 것
        assertThat(pet.items()).extracting(TargetLineResponse.Item::scheduleId).containsExactly(2L, 3L);
        assertThat(pet.moreItems()).extracting(TargetLineResponse.Item::scheduleId).containsExactly(4L, 1L);
    }

    @Test
    void 줄은_예정일이_오래_지난_순이고_오늘_처리한_줄은_아래로() {
        List<TargetLineResponse> lines = TargetLineAssembler.assemble(List.of(
                row(1).guardian(1, "가").pet(1, "a").due(TODAY).build(),
                row(2).guardian(2, "나").pet(2, "b").due(TODAY.minusDays(10)).processedToday().build(),
                row(3).guardian(3, "다").pet(3, "c").due(TODAY.minusDays(5)).build()));

        assertThat(lines).extracting(TargetLineResponse::guardianId).containsExactly(3L, 1L, 2L);
    }

    @Test
    void 누락_표시는_저장된_판정만_따른다() {
        List<TargetLineResponse> lines = TargetLineAssembler.assemble(List.of(
                row(1).due(TODAY.minusDays(20)).missedAt(TODAY.minusDays(5)).build()));
        assertThat(lines.get(0).pets().get(0).items().get(0).missed()).isTrue();
    }

    @Test
    void 목록에는_전화번호_뒤_4자리만_있다() {
        TargetLineResponse line = TargetLineAssembler.assemble(List.of(row(1).build())).get(0);
        assertThat(line.phoneLast4()).hasSize(4);
    }

    // ---- FR-TGT-004 (#173): 줄마다 선호 연락 방법 · 주의 태그 · 다음 연락 예정일, '처리됨' ----

    @Test
    void 줄마다_선호_연락_방법과_주의_태그를_싣는다() {
        TargetLineResponse line = TargetLineAssembler.assemble(List.of(
                row(1).display("SMS", List.of("SMS_ONLY", "CONTACT_TIME"), "오후 2시 이후").build())).get(0);

        assertThat(line.preferredContact()).isEqualTo("SMS");
        assertThat(line.tags()).containsExactly("SMS_ONLY", "CONTACT_TIME");
        assertThat(line.contactTimeNote()).isEqualTo("오후 2시 이후");
    }

    @Test
    void 태그가_없는_보호자는_빈_목록이고_선호_방법은_null() {
        TargetLineResponse line = TargetLineAssembler.assemble(List.of(row(1).build())).get(0);

        assertThat(line.tags()).isEmpty();
        assertThat(line.preferredContact()).isNull();
        assertThat(line.nextContactDate()).isNull();
    }

    @Test
    void 다음_연락_예정일은_줄_항목_중_가장_이른_날() {
        TargetLineResponse line = TargetLineAssembler.assemble(List.of(
                row(1).pet(1, "보리").nextContact(TODAY.plusDays(3)).build(),
                row(2).pet(2, "콩이").grooming().nextContact(TODAY.plusDays(1)).build(),
                row(3).pet(2, "콩이").vaccine("광견병", 4).build())).get(0);

        assertThat(line.nextContactDate()).isEqualTo(TODAY.plusDays(1));
    }

    @Test
    void 처리됨_줄은_가장_늦은_기록의_직원_시간_결과를_싣는다() {
        TargetLineResponse line = TargetLineAssembler.assemble(List.of(
                row(1).pet(1, "보리").processedToday("데스크 직원", TODAY.atTime(9, 5), "NO_ANSWER").build(),
                row(2).pet(2, "콩이").processedToday("원장", TODAY.atTime(14, 30), "BOOKED").build())).get(0);

        assertThat(line.processedToday()).isEqualTo(new TargetLineResponse.ProcessedToday("원장", "14:30", "BOOKED"));
    }

    @Test
    void 일부_항목만_처리한_줄은_처리됨이_아니다() {
        TargetLineResponse line = TargetLineAssembler.assemble(List.of(
                row(1).pet(1, "보리").processedToday().build(),
                row(2).pet(2, "콩이").build())).get(0);

        assertThat(line.processedToday()).isNull();
    }

    @Test
    void 문자_모의_발송만_남긴_처리됨_줄은_결과가_null() {
        TargetLineResponse line = TargetLineAssembler.assemble(List.of(
                row(1).processedToday("데스크 직원", TODAY.atTime(11, 0), null).build())).get(0);

        assertThat(line.processedToday().result()).isNull();
        assertThat(line.processedToday().time()).isEqualTo("11:00");
    }
}
