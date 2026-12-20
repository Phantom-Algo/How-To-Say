package com.howtosay.business.modules.decision.infrastructure.client;

import com.howtosay.business.modules.decision.app.cmd.DecisionJobService;
import com.howtosay.business.modules.decision.domain.service.DecisionGateway;
import com.howtosay.business.modules.decision.domain.value.DecisionInput;
import com.howtosay.business.modules.decision.domain.value.Proposal;
import com.howtosay.business.modules.decision.enums.FailureEnum;
import com.howtosay.business.modules.decision.error.DecisionException;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class DecisionWorker {
    private static final Logger log = LoggerFactory.getLogger(DecisionWorker.class);
    private final DecisionJobService jobs;
    private final DecisionGateway gateway;

    public DecisionWorker(DecisionJobService jobs, DecisionGateway gateway) {
        this.jobs = jobs;
        this.gateway = gateway;
    }

    public void runOnce() {
        Optional<DecisionInput> claimed = jobs.claimNext();
        if (claimed.isEmpty()) return;
        DecisionInput input = claimed.get();
        Proposal proposal;
        try {
            proposal = gateway.decide(input);
            if (proposal == null) {
                reportFail(input.jobId(), new DecisionException(FailureEnum.INVALID_RESULT, true));
                return;
            }
        } catch (DecisionException error) {
            reportFail(input.jobId(), error);
            return;
        } catch (RuntimeException error) {
            reportFail(input.jobId(), new DecisionException(FailureEnum.UPSTREAM, true));
            return;
        }
        try {
            jobs.complete(input.jobId(), proposal);
        } catch (RuntimeException error) {
            log.warn("decision complete failed jobId={} type={}", input.jobId(), error.getClass().getSimpleName());
        }
    }

    private void reportFail(String jobId, DecisionException failure) {
        try {
            jobs.fail(jobId, failure);
        } catch (RuntimeException error) {
            log.warn("decision fail write failed jobId={} type={}", jobId, error.getClass().getSimpleName());
        }
    }
}
