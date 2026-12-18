package com.howtosay.business.modules.decision.dto.resp;

import com.howtosay.business.modules.decision.enums.BasisEnum;
import com.howtosay.business.modules.decision.enums.ModeEnum;
import java.time.Instant;
import java.util.List;

public record ProposalResponse(String title, String action, List<String> reasons, List<Evidence> evidence,
                               List<String> warnings, ModeEnum mode, List<Conflict> conflicts) {
    public record Evidence(String source, String fact, Instant observedAt) {}
    public record Conflict(String issue, String chosen, String reason, BasisEnum basis) {}
}
