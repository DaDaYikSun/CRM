package com.dadayiksun.crm.target.domain;

import static com.dadayiksun.crm.target.domain.TargetFixtures.WEEK_END;
import static com.dadayiksun.crm.target.domain.TargetFixtures.row;
import static com.dadayiksun.crm.target.domain.TargetTab.MISSED;
import static com.dadayiksun.crm.target.domain.TargetTab.TODAY;
import static com.dadayiksun.crm.target.domain.TargetTab.WEEK;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import com.dadayiksun.crm.target.domain.TargetCandidate.ContactState;

/** 정책 2-4 표 (POL-TGT-001~010)와 DB 설계 5-2를 조건마다 하나씩 (FR-TGT-003 확인 방법). */
class TargetRulesTest {

    private static boolean in(TargetCandidate c, TargetTab tab) {
        return TargetRules.belongs(c, tab, TargetFixtures.TODAY, WEEK_END);
    }

    @Nested
    @DisplayName("POL-TGT-001: 오늘 · 이번 주(월~일)")
    class Period {

        @Test
        void 예정일이_오늘이면_오늘_탭과_이번_주_탭() {
            TargetCandidate c = row(1).due(TargetFixtures.TODAY).build();
            assertThat(in(c, TODAY)).isTrue();
            assertThat(in(c, WEEK)).isTrue();
            assertThat(in(c, MISSED)).isFalse();
        }

        @Test
        void 예정일이_지났고_누락_판정_전이면_오늘_탭() {
            assertThat(in(row(1).due(TargetFixtures.TODAY.minusDays(14)).build(), TODAY)).isTrue();
        }

        @Test
        void 예정일이_이번_주_일요일이면_이번_주_탭만() {
            TargetCandidate c = row(1).due(WEEK_END).build();
            assertThat(in(c, TODAY)).isFalse();
            assertThat(in(c, WEEK)).isTrue();
        }

        @Test
        void 노쇼_뒤_다시_연락은_예정일이_멀어도_다음_연락일부터_오늘_탭에_나온다() {
            // 노쇼 표시가 NONE + 다음 연락일을 남긴다 (POL-RSV-010, #436). 예정일은 다음 주 뒤
            TargetCandidate c = row(1).due(WEEK_END.plusDays(10)).state(ContactState.NONE)
                    .nextContact(TargetFixtures.TODAY).build();
            assertThat(in(c, TODAY)).isTrue();
            assertThat(in(c, WEEK)).isTrue();
            // 다음 연락일 전에는 아직 나오지 않는다
            TargetCandidate waiting = row(2).due(WEEK_END.plusDays(10)).state(ContactState.NONE)
                    .nextContact(TargetFixtures.TODAY.plusDays(1)).build();
            assertThat(in(waiting, TODAY)).isFalse();
        }

        @Test
        void 노쇼_뒤_전화_안_받음이면_예정일이_멀어도_다음_날_다시_오늘_탭() {
            // POL-TGT-006: 노쇼로 다시 올라온 주기에 '전화 안 받음' → NO_ANSWER + 다음 날 (PR #466 CodeRabbit 리뷰)
            TargetCandidate c = row(1).due(WEEK_END.plusDays(10)).state(ContactState.NO_ANSWER)
                    .nextContact(TargetFixtures.TODAY).build();
            assertThat(in(c, TODAY)).isTrue();
            // 예정일이 이번 주 안의 보통 '전화 안 받음'은 원래 규칙 그대로 (예정일 전이면 오늘 탭에 없음)
            TargetCandidate inWeek = row(2).due(WEEK_END).state(ContactState.NO_ANSWER)
                    .nextContact(TargetFixtures.TODAY).build();
            assertThat(in(inWeek, TODAY)).isEqualTo(!WEEK_END.isAfter(TargetFixtures.TODAY));
            assertThat(in(inWeek, WEEK)).isTrue();
        }

        @Test
        void 노쇼_뒤_다시_연락한_줄에_오늘_결과를_남겨도_그날은_오늘_탭에_남는다() {
            // POL-TGT-010: 전화 안 받음 → NO_ANSWER + 내일. 다시 연락 조건은 풀리지만 오늘 처리한 줄이라 남는다
            TargetCandidate c = row(1).due(WEEK_END.plusDays(10)).state(ContactState.NO_ANSWER)
                    .nextContact(TargetFixtures.TODAY.plusDays(1)).processedToday().build();
            assertThat(in(c, TODAY)).isTrue();
            // 오늘 처리하지 않은 대기 줄은 그대로 빠진다
            TargetCandidate waiting = row(2).due(WEEK_END.plusDays(10)).state(ContactState.NO_ANSWER)
                    .nextContact(TargetFixtures.TODAY.plusDays(1)).build();
            assertThat(in(waiting, TODAY)).isFalse();
        }

        @Test
        void 누락_판정이_있어도_노쇼_뒤에는_오늘_탭에_나오고_그동안_누락_탭에서_빠진다() {
            // POL-RSV-010 (POL-TGT-007의 예외), PR #461 CodeRabbit 리뷰. missed_at은 지표용이라 그대로 둔다
            TargetCandidate c = row(1).due(TargetFixtures.TODAY.minusDays(20)).missedAt(TargetFixtures.TODAY.minusDays(5))
                    .state(ContactState.NONE).nextContact(TargetFixtures.TODAY).build();
            assertThat(in(c, TODAY)).isTrue();
            assertThat(in(c, TargetTab.MISSED)).isFalse();
        }

        @Test
        void 예정일이_다음_주_월요일이면_어느_탭에도_없다() {
            TargetCandidate c = row(1).due(WEEK_END.plusDays(1)).build();
            assertThat(in(c, TODAY)).isFalse();
            assertThat(in(c, WEEK)).isFalse();
        }
    }

    @Nested
    @DisplayName("누락 탭: 저장된 missed_at만 (T13, POL-MISS-001)")
    class Missed {

        @Test
        void 누락_판정이_저장되면_누락_탭에만_나온다() {
            TargetCandidate c = row(1).due(TargetFixtures.TODAY.minusDays(15)).missedAt(TargetFixtures.TODAY).build();
            assertThat(in(c, MISSED)).isTrue();
            assertThat(in(c, TODAY)).isFalse();
            assertThat(in(c, WEEK)).isFalse();
        }

        @Test
        void 예정일_14일_뒤_당일은_판정이_없어_누락_탭에_없다() {
            TargetCandidate c = row(1).due(TargetFixtures.TODAY.minusDays(14)).build();
            assertThat(in(c, MISSED)).isFalse();
        }

        @Test
        void POL_TGT_007_예약하고_오지_않아_누락이_저장되면_누락_탭에_다시_나온다() {
            TargetCandidate c = row(1).due(TargetFixtures.TODAY.minusDays(15)).missedAt(TargetFixtures.TODAY)
                    .state(ContactState.BOOKED).build();
            assertThat(in(c, MISSED)).isTrue();
        }

        @Test
        void 거절_다른_병원_2일차_마침은_누락_탭에도_없다() {
            for (ContactState s : new ContactState[] {ContactState.REFUSED, ContactState.OTHER_HOSPITAL, ContactState.CLOSED}) {
                TargetCandidate c = row(1).missedAt(TargetFixtures.TODAY).state(s).build();
                assertThat(in(c, MISSED)).as(s.name()).isFalse();
            }
        }
    }

    @Nested
    @DisplayName("POL-TGT-002 ~ 004: 늘 빠짐")
    class AlwaysExcluded {

        @Test
        void POL_TGT_002_무지개다리_아이는_어느_탭에도_없다() {
            TargetCandidate c = row(1).rainbow().build();
            TargetCandidate missed = row(2).rainbow().missedAt(TargetFixtures.TODAY).build();
            assertThat(in(c, TODAY)).isFalse();
            assertThat(in(c, WEEK)).isFalse();
            assertThat(in(missed, MISSED)).isFalse();
        }

        @Test
        void POL_TGT_003_같은_집_보류는_보류_끝날까지_빠지고_다음_날_올라온다() {
            assertThat(in(row(1).holdUntil(TargetFixtures.TODAY).build(), TODAY)).isFalse();
            assertThat(in(row(1).holdUntil(TargetFixtures.TODAY.plusDays(10)).missedAt(TargetFixtures.TODAY).build(), MISSED)).isFalse();
            assertThat(in(row(1).holdUntil(TargetFixtures.TODAY.minusDays(1)).build(), TODAY)).isTrue();
        }

        @Test
        void POL_TGT_004_연락_원치_않음_보호자는_빠진다() {
            assertThat(in(row(1).noContact().build(), TODAY)).isFalse();
            assertThat(in(row(1).noContact().missedAt(TargetFixtures.TODAY).build(), MISSED)).isFalse();
        }
    }

    @Nested
    @DisplayName("POL-TGT-005 ~ 009: 연락 결과로 빠짐")
    class ByContact {

        @Test
        void POL_TGT_005_006_다음_연락_예정일_전에는_빠지고_그날_올라온다() {
            assertThat(in(row(1).state(ContactState.NO_ANSWER).nextContact(TargetFixtures.TODAY.plusDays(1)).build(), TODAY)).isFalse();
            assertThat(in(row(1).state(ContactState.NO_ANSWER).nextContact(TargetFixtures.TODAY).build(), TODAY)).isTrue();
            assertThat(in(row(1).missedAt(TargetFixtures.TODAY).nextContact(TargetFixtures.TODAY.plusDays(3)).build(), MISSED)).isFalse();
        }

        @Test
        void POL_TGT_007_008_009_예약함_거절_다른_병원_2일차_마침은_이번_주기_동안_빠진다() {
            for (ContactState s : new ContactState[] {ContactState.BOOKED, ContactState.REFUSED, ContactState.OTHER_HOSPITAL, ContactState.CLOSED}) {
                assertThat(in(row(1).state(s).build(), TODAY)).as(s.name()).isFalse();
                assertThat(in(row(1).state(s).build(), WEEK)).as(s.name()).isFalse();
            }
        }

        @Test
        void 번호_오류는_연락_결과로_빠지지_않는다() {
            assertThat(in(row(1).state(ContactState.WRONG_NUMBER).build(), TODAY)).isTrue();
        }

        @Test
        void POL_TGT_010_오늘_결과를_남긴_줄은_그날은_오늘_탭에_남는다() {
            TargetCandidate c = row(1).state(ContactState.BOOKED).processedToday().build();
            assertThat(in(c, TODAY)).isTrue();
            assertThat(in(c, WEEK)).isTrue();
        }

        @Test
        void 오늘_처리했어도_무지개다리_보류_연락_원치_않음은_빠진다() {
            assertThat(in(row(1).processedToday().noContact().build(), TODAY)).isFalse();
            assertThat(in(row(1).processedToday().noContact().build(), TargetTab.DONE)).isFalse();
        }

        @Test
        void 처리됨_탭은_누락_줄에_오늘_거절을_남겨도_보인다() {
            TargetCandidate c = row(1).due(TargetFixtures.TODAY.minusDays(20)).missedAt(TargetFixtures.TODAY.minusDays(6))
                    .state(ContactState.REFUSED).processedToday().build();
            assertThat(in(c, MISSED)).isFalse();
            assertThat(in(c, TargetTab.DONE)).isTrue();
            assertThat(in(row(2).build(), TargetTab.DONE)).isFalse();
        }
    }
}
