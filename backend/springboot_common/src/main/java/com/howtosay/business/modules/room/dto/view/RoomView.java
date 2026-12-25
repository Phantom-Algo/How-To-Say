package com.howtosay.business.modules.room.dto.view;

import com.howtosay.business.modules.decision.domain.value.Proposal;
import com.howtosay.business.modules.decision.enums.FailureEnum;
import com.howtosay.business.modules.room.enums.RoleEnum;
import com.howtosay.business.modules.round.domain.value.Questionnaire;
import com.howtosay.business.modules.round.domain.value.Tally;
import com.howtosay.business.modules.round.enums.PhaseEnum;
import java.time.Instant;

/** Shared can be cached by revision. All other fields belong to the caller or database clock. */
public record RoomView(Shared shared, RoleEnum role, String code, String notice, Instant serverNow,
                       boolean eligible, boolean submitted, boolean voted) {
    public record Shared(String roomId, String goal, int memberCount, int revision, long lastEventSeq,
                         Instant codeExpiresAt, Round current) {}
    public record Round(String roundId, int number, PhaseEnum phase, String goal, String prompt, String notice,
                        Questionnaire questionnaire, int collectSeconds, int promptRev, int noticeRev,
                        int eligibleCount, Instant deadlineAt, Proposal proposal, Tally tally,
                        FailureEnum failure, boolean canRetry, Questionnaire template) {}
}
