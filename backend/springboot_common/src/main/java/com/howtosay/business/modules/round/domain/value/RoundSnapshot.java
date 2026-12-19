package com.howtosay.business.modules.round.domain.value;

import com.howtosay.business.modules.decision.domain.value.Proposal;
import com.howtosay.business.modules.decision.enums.FailureEnum;
import com.howtosay.business.modules.round.enums.PhaseEnum;
import java.time.Instant;

public record RoundSnapshot(String roundId, int number, PhaseEnum phase, String goal,
                            String prompt, String notice, Questionnaire questionnaire, int collectSeconds,
                            int promptRev, int noticeRev, int eligibleCount, Instant deadlineAt,
                            Instant collectionClosedAt, String activeJobId,
                            Proposal proposal, Tally tally, FailureEnum failure, boolean canRetry) {}
