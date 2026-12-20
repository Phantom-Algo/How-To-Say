package com.howtosay.business.modules.decision.domain.repository;

import com.howtosay.business.modules.decision.domain.value.DecisionJobRecord;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface DecisionJobRepository extends DecisionJobPort {
    Optional<DecisionJobRecord> findClaimCandidate();
    Optional<DecisionJobRecord> findById(String jobId);
    Optional<DecisionJobRecord> lockById(String jobId);
    boolean markRunning(String jobId, Instant leaseUntil);
    boolean markSucceeded(String jobId);
    boolean markFailed(String jobId, String errorCode);
    void cancelPending(String jobId);
    List<DecisionJobRecord> findExpiredRunning(Instant now);
}
