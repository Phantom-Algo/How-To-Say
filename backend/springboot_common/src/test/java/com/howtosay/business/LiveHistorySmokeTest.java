package com.howtosay.business;

import com.howtosay.business.modules.decision.domain.value.DecisionInput;
import com.howtosay.business.modules.decision.enums.ModeEnum;
import com.howtosay.business.modules.decision.error.DecisionException;
import com.howtosay.business.modules.decision.infrastructure.client.GrpcDecisionGateway;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties = {"agent.mode=grpc", "spring.flyway.enabled=false"})
@EnabledIfSystemProperty(named = "hts.grpc.live", matches = "true")
class LiveHistorySmokeTest {
    @Autowired GrpcDecisionGateway gateway;

    @Test
    void questionnaireThenDirectThenClear() throws Exception {
        var sample = DecisionContractTest.sample();
        String session = UUID.randomUUID().toString();
        var first = new DecisionInput(sample.jobId(), sample.goal(), sample.prompt(),
                sample.questionnaire(), sample.answers(), sample.asOf(), session, "");
        var next = new DecisionInput(UUID.randomUUID().toString(), first.goal(), "改成明天中午，预算不变",
                null, List.of(), first.asOf().plusSeconds(60), session, first.jobId());
        try {
            assertThat(gateway.decide(first).mode()).isIn(ModeEnum.LIVE, ModeEnum.DEGRADED);
            var result = gateway.decide(next);
            assertThat(result.evidence()).extracting("observedAt").containsExactly(next.asOf(), first.asOf());
            assertThat(gateway.decide(next)).isEqualTo(result);
        } finally {
            gateway.clearHistory(session);
        }
        assertThatThrownBy(() -> gateway.decide(next)).isInstanceOfSatisfying(DecisionException.class,
                error -> assertThat(error.canRetry(1)).isFalse());
    }
}
