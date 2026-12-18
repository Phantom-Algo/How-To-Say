package com.howtosay.business.modules.decision.domain.service;

import com.howtosay.business.modules.decision.domain.value.DecisionInput;
import com.howtosay.business.modules.decision.domain.value.Proposal;

@FunctionalInterface
public interface DecisionGateway {
    Proposal decide(DecisionInput input);
}
