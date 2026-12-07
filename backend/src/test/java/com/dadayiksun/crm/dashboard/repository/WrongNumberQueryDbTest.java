package com.dadayiksun.crm.dashboard.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;

import com.dadayiksun.crm.support.RealDbTest;

/**
 * S-02 ④ 번호 오류 보호자 모음 조회를 실제 MySQL로 본다 (FR-DASH-004, DB 설계 5-4, #325).
 * 보호자마다 가장 최근 WRONG_NUMBER 연락 한 줄(같은 시각이면 ID가 큰 행), 연락 기록이 없는 보호자는 맨 뒤 (NULL 뒤로).
 */
@Tag("db")
@EnabledIf("com.dadayiksun.crm.support.TestDatabase#available")
class WrongNumberQueryDbTest extends RealDbTest {

    @Autowired
    private WrongNumberQuery query;

    @Test
    void 가장_최근_번호_오류_연락의_날짜와_직원을_보이고_기록이_없는_보호자는_맨_뒤() {
        long desk = staff("데스크가");
        long other = staff("데스크나");
        long later = staff("데스크다");

        // 보호자 A: 번호 오류 연락 세 번. 가장 늦은 시각 두 줄은 시각이 같아 ID가 큰 행(데스크다)
        long a = guardian(desk, "WRONG");
        long aPet = pet(a, "보리", desk);
        long aRainbow = pet(a, "구름", desk);
        rainbow(aRainbow);
        long aSchedule = groomingSchedule(aPet, LocalDate.of(2020, 1, 1));
        phoneContact(aSchedule, "WRONG_NUMBER", LocalDateTime.of(2020, 3, 1, 10, 0), desk);
        phoneContact(aSchedule, "WRONG_NUMBER", LocalDateTime.of(2020, 3, 5, 9, 30), other);
        phoneContact(aSchedule, "WRONG_NUMBER", LocalDateTime.of(2020, 3, 5, 9, 30), later);
        // 번호 오류가 아닌 더 늦은 연락은 보지 않는다
        phoneContact(aSchedule, "NO_ANSWER", LocalDateTime.of(2020, 3, 9, 9, 0), desk);

        // 보호자 B: A보다 이른 번호 오류 한 번
        long b = guardian(desk, "WRONG");
        long bSchedule = groomingSchedule(pet(b, "콩이", desk), LocalDate.of(2020, 1, 1));
        phoneContact(bSchedule, "WRONG_NUMBER", LocalDateTime.of(2020, 3, 2, 11, 0), desk);

        // 보호자 C: 번호 오류 상태지만 연락 기록이 없다 (예: 시드 · 직접 표시) → 날짜 · 직원 null, 맨 뒤
        long c = guardian(desk, "WRONG");
        pet(c, "두부", desk);

        // 보호자 D: 번호 오류 연락은 있지만 번호를 고쳐 OK → 목록에 없다
        long d = guardian(desk, "OK");
        long dSchedule = groomingSchedule(pet(d, "마루", desk), LocalDate.of(2020, 1, 1));
        phoneContact(dSchedule, "WRONG_NUMBER", LocalDateTime.of(2020, 3, 3, 11, 0), desk);

        long total = query.count();
        List<WrongNumberQuery.Row> mine = query.page((int) total, 0).stream()
                .filter(r -> Set.of(a, b, c, d).contains(r.guardianId())).toList();

        assertThat(mine).extracting(WrongNumberQuery.Row::guardianId).containsExactly(a, b, c);

        WrongNumberQuery.Row rowA = mine.get(0);
        assertThat(rowA.wrongMarkedOn()).isEqualTo(LocalDate.of(2020, 3, 5));
        assertThat(rowA.wrongMarkedBy()).isEqualTo("데스크다");
        assertThat(rowA.petNames()).containsExactly("보리"); // 무지개다리 아이는 빼고
        assertThat(rowA.phoneLast4()).isEqualTo("0000");
        assertThat(rowA.phoneCheckedAt()).isEqualTo(LocalDate.of(2026, 11, 1));

        assertThat(mine.get(1).wrongMarkedOn()).isEqualTo(LocalDate.of(2020, 3, 2));
        assertThat(mine.get(2).wrongMarkedOn()).isNull();
        assertThat(mine.get(2).wrongMarkedBy()).isNull();
        assertThat(mine.get(2).petNames()).containsExactly("두부");
    }

    @Test
    void 기록이_없는_보호자는_기록이_있는_모든_보호자_뒤에_온다() {
        long desk = staff("데스크가");
        long none = guardian(desk, "WRONG");
        pet(none, "두부", desk); // 활성 아이가 있어야 모음에 나온다 (#639)
        long some = guardian(desk, "WRONG");
        long schedule = groomingSchedule(pet(some, "보리", desk), LocalDate.of(2020, 1, 1));
        // 아주 오래전 기록이어도 기록이 있으면 null보다 앞
        phoneContact(schedule, "WRONG_NUMBER", LocalDateTime.of(2000, 1, 1, 0, 0), desk);

        List<WrongNumberQuery.Row> all = query.page((int) query.count(), 0);
        int nullIndex = indexOf(all, none);
        int someIndex = indexOf(all, some);

        assertThat(someIndex).isLessThan(nullIndex);
        // null인 줄 앞에는 기록이 있는 줄만, 뒤에는 null인 줄만
        assertThat(all.subList(0, someIndex + 1)).allSatisfy(r -> assertThat(r.wrongMarkedOn()).isNotNull());
        assertThat(all.subList(nullIndex, all.size())).allSatisfy(r -> assertThat(r.wrongMarkedOn()).isNull());
    }

    @Test
    void 활성_아이가_없는_보호자는_수와_목록에_나오지_않는다() {
        long desk = staff("데스크가");
        long before = query.count();
        long onlyRainbow = guardian(desk, "WRONG"); // 하나뿐인 아이가 무지개다리 (POL-END-002, #639)
        rainbow(pet(onlyRainbow, "구름", desk));
        long noPet = guardian(desk, "WRONG");
        long active = guardian(desk, "WRONG");
        pet(active, "보리", desk);

        assertThat(query.count()).isEqualTo(before + 1);
        assertThat(query.page((int) query.count(), 0)).extracting(WrongNumberQuery.Row::guardianId)
                .contains(active).doesNotContain(onlyRainbow, noPet);
    }

    private static int indexOf(List<WrongNumberQuery.Row> rows, long guardianId) {
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).guardianId() == guardianId) {
                return i;
            }
        }
        throw new AssertionError("목록에 없음: " + guardianId);
    }
}
