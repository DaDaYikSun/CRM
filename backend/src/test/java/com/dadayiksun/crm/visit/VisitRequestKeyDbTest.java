package com.dadayiksun.crm.visit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;

import com.dadayiksun.crm.auth.domain.CurrentStaff;
import com.dadayiksun.crm.auth.domain.Role;
import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.support.RealDbTest;
import com.dadayiksun.crm.visit.dto.RecordVisitRequest;
import com.dadayiksun.crm.visit.service.VisitService;

/**
 * 방문 저장 요청 번호 (#625, V13). 저장은 끝났는데 응답이 실패로 보여 같은 번호로 다시 보낸 요청이 방문을 두 번 만들지 않는지,
 * 번호가 DB에 남아 새 트랜잭션(= 서버를 다시 켠 것과 같다)에서도 판정되는지 실제 DB로 확인한다.
 */
@Tag("db")
@EnabledIf("com.dadayiksun.crm.support.TestDatabase#available")
class VisitRequestKeyDbTest extends RealDbTest {

    @Autowired
    private VisitService visits;
    @Autowired
    private KstClock clock;

    /** 테스트는 행을 지우지 않으므로 번호는 실행마다 새로 만든다 (고정 글자면 다시 돌릴 때 지난 행과 겹친다) */
    private static String newKey() {
        return UUID.randomUUID().toString();
    }

    private RecordVisitRequest grooming(String memo) {
        return new RecordVisitRequest("GROOMING", null, clock.today(), memo);
    }

    private int visitCount(long petId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM visit WHERE pet_id = ?", Integer.class, petId);
    }

    @Test
    void 같은_번호로_다시_보내면_방문은_하나이고_같은_visit_id를_돌려준다() {
        long desk = staff("데스크가");
        long p = pet(guardian(desk, "OK"), "보리", desk);
        CurrentStaff me = new CurrentStaff(desk, Role.DESK);
        String key1 = newKey();

        VisitService.Recorded first = tx().execute(s -> visits.record(p, grooming(null), me, key1));
        VisitService.Recorded again = tx().execute(s -> visits.record(p, grooming(null), me, key1));

        assertThat(first.replayed()).isFalse();
        assertThat(again.replayed()).isTrue();
        assertThat(again.visitId()).isEqualTo(first.visitId());
        assertThat(visitCount(p)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT request_key FROM visit WHERE visit_id = ?", String.class, first.visitId()))
                .isEqualTo(key1);
    }

    @Test
    void 같은_번호에_내용이_다르면_409이고_방문은_늘지_않는다() {
        long desk = staff("데스크나");
        long p = pet(guardian(desk, "OK"), "초코", desk);
        CurrentStaff me = new CurrentStaff(desk, Role.DESK);
        String key2 = newKey();
        tx().execute(s -> visits.record(p, grooming("처음"), me, key2));

        assertThatThrownBy(() -> tx().execute(s -> visits.record(p, grooming("고침"), me, key2)))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.IDEMPOTENCY_BODY_CHANGED));
        assertThat(visitCount(p)).isEqualTo(1);
    }

    @Test
    void 번호가_없는_방문은_번호_칸이_비고_같은_날_중복은_지금처럼_400() {
        long desk = staff("데스크다");
        long p = pet(guardian(desk, "OK"), "콩이", desk);
        CurrentStaff me = new CurrentStaff(desk, Role.DESK);
        String key3 = newKey();
        tx().execute(s -> visits.record(p, grooming(null), me, null));

        assertThat(jdbc.queryForObject("SELECT request_key FROM visit WHERE pet_id = ?", String.class, p)).isNull();
        assertThatThrownBy(() -> tx().execute(s -> visits.record(p, grooming(null), me, key3)))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.VALIDATION_FAILED));
        assertThat(visitCount(p)).isEqualTo(1);
    }
}
