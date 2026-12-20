package com.howtosay.business.modules.decision.domain.value;

import java.time.Instant;

public record DecisionJobRecord(String jobId, String roundId, int attempt, String status,
                                Instant leaseUntil, String errorCode, String roomId) {}
