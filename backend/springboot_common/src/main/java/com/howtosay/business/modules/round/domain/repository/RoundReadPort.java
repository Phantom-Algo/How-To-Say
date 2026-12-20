package com.howtosay.business.modules.round.domain.repository;

import com.howtosay.business.modules.round.domain.value.RoundMemberRecord;
import com.howtosay.business.modules.round.domain.value.RoundSnapshot;
import java.util.Optional;

/** Cross-module read port for room snapshots; round tables are owned by the round module. */
public interface RoundReadPort {
    Optional<RoundSnapshot> findById(String roundId);
    Optional<RoundSnapshot> findPreviousQuestionnaire(String roomId, int number);
    Optional<RoundMemberRecord> findMember(String roundId, String userId);
}
