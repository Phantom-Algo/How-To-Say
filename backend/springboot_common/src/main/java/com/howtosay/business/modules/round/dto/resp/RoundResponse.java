package com.howtosay.business.modules.round.dto.resp;

import com.howtosay.business.modules.decision.dto.resp.ProposalResponse;
import com.howtosay.business.modules.decision.enums.FailureEnum;
import com.howtosay.business.modules.round.enums.PhaseEnum;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;

public record RoundResponse(String roundId, int number, PhaseEnum phase, Config config, int promptRev,
                            int noticeRev, int eligibleCount, Instant deadlineAt, boolean submitted, boolean voted,
                            ProposalResponse proposal, TallyResponse tally, FailureEnum failure, boolean canRetry,
                            boolean eligible, String goal,
                            @JsonInclude(JsonInclude.Include.NON_NULL) Template questionnaireTemplate) {
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Config(String type, String prompt, String notice, List<Section> sections, Integer collectSeconds) {}
    public record Template(List<Section> sections, int collectSeconds) {}
    public record Section(String key, String title) {}
}
