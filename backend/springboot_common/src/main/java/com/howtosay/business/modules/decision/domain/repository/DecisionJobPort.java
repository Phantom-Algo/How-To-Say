package com.howtosay.business.modules.decision.domain.repository;

public interface DecisionJobPort {
    /** Insert attempt=1 PENDING job for a round whose collection is closing; returns job_id. */
    String enqueueInitial(String roundId);
    /** Insert attempt=2 PENDING job for a retryable FAILED round; returns job_id. */
    String enqueueRetry(String roundId);
}
