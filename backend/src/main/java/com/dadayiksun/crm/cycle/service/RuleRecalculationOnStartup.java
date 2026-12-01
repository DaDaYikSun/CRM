package com.dadayiksun.crm.cycle.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 앱이 켜질 때 접종 규칙으로 아직 오지 않은 예정일을 한 번 다시 계산한다 (FR-CYC-003, POL-CYC-005, PR #221 리뷰).
 * 규칙 행은 마이그레이션(V4 등)으로도 바뀌는데, 마이그레이션은 이미 있는 예정 일정을 고치지 못한다.
 * 그래서 새 규칙 종류의 첫 예정을 만들고, 바뀐 규칙의 아직 오지 않은 예정일을 고친다.
 * 지난 예정일 · 누락 판정 · 완료 행은 그대로다. 규칙이 그대로면 결과도 그대로라 여러 번 켜도 바뀌는 것이 없다.
 * 이어서 누락 판정도 한 번 돈다: 0시에 서버가 꺼져 있던 날(재배포 등)의 판정을 보충한다 (FR-CYC-004, K20, #319).
 * 판정은 원래 판정일을 넣고 이미 판정한 주기는 건드리지 않아 여러 번 돌아도 같다.
 * 더미 적재기보다 먼저 돈다 (빈 DB면 할 일이 없다).
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RuleRecalculationOnStartup implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(RuleRecalculationOnStartup.class);

    private final CycleService cycle;
    private final MissJudgementJob missJudgement;

    public RuleRecalculationOnStartup(CycleService cycle, MissJudgementJob missJudgement) {
        this.cycle = cycle;
        this.missJudgement = missJudgement;
    }

    @Override
    public void run(ApplicationArguments args) {
        long started = System.currentTimeMillis();
        cycle.recalculateByRule();
        log.info("접종 규칙으로 아직 오지 않은 예정일을 다시 계산했습니다 ({}ms)", System.currentTimeMillis() - started);
        missJudgement.run(); // 다시 계산 뒤: 지난 예정일은 다시 계산하지 않으므로 순서와 상관없이 같은 결과
    }
}
