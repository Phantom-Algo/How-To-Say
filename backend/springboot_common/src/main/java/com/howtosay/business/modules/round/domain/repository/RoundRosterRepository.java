package com.howtosay.business.modules.round.domain.repository;

import com.howtosay.business.modules.round.domain.value.RoundMemberRecord;
import java.util.Optional;

public interface RoundRosterRepository {
    void freeze(String roundId, String roomId);
    Optional<RoundMemberRecord> findMember(String roundId, String userId);
    boolean markSubmitted(String roundId, String userId, long membershipEpoch);
    boolean markVoted(String roundId, String userId, long membershipEpoch);
    int countSubmitted(String roundId);
}
