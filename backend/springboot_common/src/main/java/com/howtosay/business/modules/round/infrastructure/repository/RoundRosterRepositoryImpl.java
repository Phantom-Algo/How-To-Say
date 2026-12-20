package com.howtosay.business.modules.round.infrastructure.repository;

import com.howtosay.business.modules.round.domain.repository.RoundRosterRepository;
import com.howtosay.business.modules.round.domain.value.RoundMemberRecord;
import com.howtosay.business.modules.round.infrastructure.converter.RoundConverter;
import com.howtosay.business.modules.round.infrastructure.mapper.RoundCommandMapper;
import java.util.Optional;
import org.springframework.stereotype.Repository;

@Repository
public class RoundRosterRepositoryImpl implements RoundRosterRepository {
    private final RoundCommandMapper rounds;
    private final RoundConverter converter;

    public RoundRosterRepositoryImpl(RoundCommandMapper rounds, RoundConverter converter) {
        this.rounds = rounds;
        this.converter = converter;
    }

    @Override
    public void freeze(String roundId, String roomId) {
        rounds.freezeMembers(roundId, roomId);
    }

    @Override
    public Optional<RoundMemberRecord> findMember(String roundId, String userId) {
        return Optional.ofNullable(converter.toMember(rounds.selectMember(roundId, userId)));
    }

    @Override
    public boolean markSubmitted(String roundId, String userId, long membershipEpoch) {
        return rounds.markSubmitted(roundId, userId, membershipEpoch) == 1;
    }

    @Override
    public boolean markVoted(String roundId, String userId, long membershipEpoch) {
        return rounds.markVoted(roundId, userId, membershipEpoch) == 1;
    }

    @Override
    public int countSubmitted(String roundId) {
        return rounds.countSubmitted(roundId);
    }
}
