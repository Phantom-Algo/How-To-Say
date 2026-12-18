package com.howtosay.business.modules.decision.assembler;

import com.howtosay.business.modules.decision.domain.value.Proposal;
import com.howtosay.business.modules.decision.dto.resp.ProposalResponse;

public final class ProposalResponseAssembler {
    private ProposalResponseAssembler() {}

    public static ProposalResponse toResponse(Proposal p) {
        var evidence = p.evidence().stream().map(e ->
                new ProposalResponse.Evidence(e.source(), e.fact(), e.observedAt())).toList();
        var conflicts = p.conflicts().stream().map(c ->
                new ProposalResponse.Conflict(c.issue(), c.chosen(), c.reason(), c.basis())).toList();
        return new ProposalResponse(p.title(), p.action(), p.reasons(), evidence, p.warnings(), p.mode(), conflicts);
    }
}
