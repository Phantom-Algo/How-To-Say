package com.howtosay.business.modules.decision.error;

import com.howtosay.business.modules.decision.enums.FailureEnum;

public final class DecisionException extends RuntimeException {
    private final FailureEnum failure;
    private final boolean retryable;

    public DecisionException(FailureEnum failure, boolean retryable) {
        super(failure.name());
        this.failure = failure;
        this.retryable = retryable;
    }

    public FailureEnum failure() { return failure; }
    public boolean canRetry(int attempt) { return retryable && attempt == 1; }
}
