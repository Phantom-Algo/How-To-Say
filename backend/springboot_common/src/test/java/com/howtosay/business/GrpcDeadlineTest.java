package com.howtosay.business;

import com.howtosay.agent.v1.DecisionServiceGrpc;
import com.howtosay.business.modules.decision.error.DecisionException;
import com.howtosay.business.modules.decision.infrastructure.client.GrpcDecisionGateway;
import com.howtosay.business.modules.decision.domain.value.DecisionInput;
import io.grpc.CallOptions;
import io.grpc.Channel;
import io.grpc.ClientCall;
import io.grpc.MethodDescriptor;
import io.grpc.Status;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GrpcDeadlineTest {
    @Test
    void configuredDeadlineIsAppliedToCall() throws Exception {
        var options = new AtomicReference<CallOptions>();
        var channel = new Channel() {
            @Override
            public <ReqT, RespT> ClientCall<ReqT, RespT> newCall(
                    MethodDescriptor<ReqT, RespT> method, CallOptions callOptions) {
                options.set(callOptions);
                throw Status.UNAVAILABLE.asRuntimeException();
            }

            @Override
            public String authority() {
                return "test";
            }
        };
        var input = DecisionContractTest.sample();
        new ApplicationContextRunner()
                .withPropertyValues("agent.mode=grpc", "agent.grpc-deadline-seconds=10")
                .withBean(DecisionServiceGrpc.DecisionServiceBlockingStub.class,
                        () -> DecisionServiceGrpc.newBlockingStub(channel))
                .withUserConfiguration(GrpcDecisionGateway.class)
                .run(context -> {
                    assertThatThrownBy(() -> context.getBean(GrpcDecisionGateway.class).decide(input))
                            .isInstanceOf(DecisionException.class);
                    assertThat(options.get().getDeadline().timeRemaining(TimeUnit.MILLISECONDS))
                            .isBetween(1L, 10000L);
                    assertThat(options.get().isWaitForReady()).isFalse();
                    var retry = new DecisionInput("retry", input.goal(), input.prompt(), input.questionnaire(),
                            input.answers(), input.asOf(), input.sessionId(), input.parentJobId(), true);
                    assertThatThrownBy(() -> context.getBean(GrpcDecisionGateway.class).decide(retry))
                            .isInstanceOf(DecisionException.class);
                    assertThat(options.get().isWaitForReady()).isTrue();
                    assertThat(options.get().getDeadline().timeRemaining(TimeUnit.MILLISECONDS))
                            .isBetween(1L, 10000L);
                });
    }
}
