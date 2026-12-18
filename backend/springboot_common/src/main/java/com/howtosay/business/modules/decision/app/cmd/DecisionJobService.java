package com.howtosay.business.modules.decision.app.cmd;

import com.howtosay.business.modules.decision.domain.value.DecisionInput;
import com.howtosay.business.modules.decision.domain.value.Proposal;
import com.howtosay.business.modules.decision.error.DecisionException;
import java.time.Duration;
import java.util.Optional;

/** Separate short transactions. Complete/fail must discard stale jobs, including cancelled rooms. */
public interface DecisionJobService {
    Duration LEASE = Duration.ofSeconds(65);

    Optional<DecisionInput> claimNext();
    void complete(String jobId, Proposal proposal);
    void fail(String jobId, DecisionException failure);
    void expireLeases();
}
