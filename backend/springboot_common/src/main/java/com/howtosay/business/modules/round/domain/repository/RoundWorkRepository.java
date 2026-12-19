package com.howtosay.business.modules.round.domain.repository;

import com.howtosay.business.modules.round.domain.value.RoundInsert;
import com.howtosay.business.modules.round.domain.value.RoundSnapshot;
import com.howtosay.business.modules.round.enums.PhaseEnum;
import java.time.Instant;
import java.util.Optional;

public interface RoundWorkRepository {
    Optional<RoundSnapshot> lockById(String roomId, String roundId);
    void insert(RoundInsert insert);
    void updatePhase(String roundId, PhaseEnum phase);
    void updateClosed(String roundId, PhaseEnum phase, Instant collectionClosedAt, String activeJobId);
    void startVote(String roundId, Instant deadlineAt);
    void settleVote(String roundId, Instant closedAt, String tallyJson);
    void markPublished(String roundId, String proposalJson);
    void markFailed(String roundId, String failure, boolean canRetry);
    void startRetry(String roundId, String jobId);
}
