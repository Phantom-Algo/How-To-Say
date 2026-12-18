package com.howtosay.business;

import com.howtosay.business.modules.decision.domain.service.DecisionGateway;
import com.howtosay.business.modules.decision.enums.ModeEnum;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {"agent.mode=grpc", "spring.flyway.enabled=false"})
@EnabledIfSystemProperty(named = "hts.grpc.smoke", matches = "true")
class GrpcSmokeTest {
    @Autowired DecisionGateway gateway;

    @Test
    void pythonDemo() throws Exception {
        assertThat(gateway.decide(DecisionContractTest.sample()).mode()).isEqualTo(ModeEnum.DEMO);
    }
}
