package com.howtosay.business.modules.decision.infrastructure.client;

import com.howtosay.agent.v1.ClearHistoryRequest;
import com.howtosay.agent.v1.DecisionServiceGrpc.DecisionServiceBlockingStub;
import com.howtosay.business.modules.decision.domain.service.DecisionGateway;
import com.howtosay.business.modules.decision.domain.value.DecisionInput;
import com.howtosay.business.modules.decision.domain.value.Proposal;
import com.howtosay.business.modules.decision.enums.FailureEnum;
import com.howtosay.business.modules.decision.error.DecisionException;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.util.concurrent.TimeUnit;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "agent.mode", havingValue = "grpc")
public record GrpcDecisionGateway(DecisionServiceBlockingStub stub,
        @Value("${agent.grpc-deadline-seconds}") long deadlineSeconds) implements DecisionGateway {
    public void clearHistory(String sessionId) {
        stub.withDeadlineAfter(deadlineSeconds, TimeUnit.SECONDS)
                .clearHistory(ClearHistoryRequest.newBuilder().setSessionId(sessionId).build());
    }

    public Proposal decide(DecisionInput input) {
        try {
            // A recovering channel may still be backing off when the owner uses the only retry.
            var call = stub.withDeadlineAfter(deadlineSeconds, TimeUnit.SECONDS);
            if (input.manualRetry()) call = call.withWaitForReady();
            var result = call.decide(DecisionProtoAdapter.encode(input));
            return DecisionProtoAdapter.decode(input.jobId(), result);
        } catch (StatusRuntimeException ex) {
            throw mapError(ex.getStatus().getCode());
        }
    }

    public static DecisionException mapError(Status.Code code) {
        return switch (code) {
            case DEADLINE_EXCEEDED -> new DecisionException(FailureEnum.TIMEOUT, true);
            case DATA_LOSS -> new DecisionException(FailureEnum.INVALID_RESULT, true);
            case INVALID_ARGUMENT, UNAUTHENTICATED, PERMISSION_DENIED, UNIMPLEMENTED ->
                    new DecisionException(FailureEnum.UPSTREAM, false);
            default -> new DecisionException(FailureEnum.UPSTREAM, true);
        };
    }
}
