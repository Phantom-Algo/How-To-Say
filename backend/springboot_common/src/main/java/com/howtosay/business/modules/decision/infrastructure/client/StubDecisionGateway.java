package com.howtosay.business.modules.decision.infrastructure.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.protobuf.util.JsonFormat;
import com.howtosay.agent.v1.DecisionResult;
import com.howtosay.business.modules.decision.domain.service.DecisionGateway;
import com.howtosay.business.modules.decision.domain.value.DecisionInput;
import com.howtosay.business.modules.decision.domain.value.Proposal;
import java.io.IOException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "agent.mode", havingValue = "stub")
public class StubDecisionGateway implements DecisionGateway {
    private final DecisionResult sample;

    public StubDecisionGateway(ObjectMapper mapper) throws IOException {
        try (var data = new ClassPathResource("grpc-examples.json").getInputStream()) {
            var builder = DecisionResult.newBuilder();
            JsonFormat.parser().merge(mapper.readTree(data).required("DecisionResult").toString(), builder);
            sample = builder.build();
            if (!sample.getProposal().getMode().name().equals("DEMO")) throw new IOException("fixture must be DEMO");
        }
    }

    public Proposal decide(DecisionInput input) {
        return DecisionProtoAdapter.decode(input.jobId(), sample.toBuilder().setJobId(input.jobId()).build());
    }
}
