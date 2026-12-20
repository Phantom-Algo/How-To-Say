package com.howtosay.business.modules.round.infrastructure.repository;

import com.howtosay.business.modules.round.domain.repository.RoundReadPort;
import com.howtosay.business.modules.round.domain.value.RoundMemberRecord;
import com.howtosay.business.modules.round.domain.value.RoundSnapshot;
import com.howtosay.business.modules.round.infrastructure.converter.RoundConverter;
import com.howtosay.business.modules.round.infrastructure.mapper.RoundReadMapper;
import java.util.Optional;
import org.springframework.stereotype.Repository;

@Repository
public class RoundReadPortImpl implements RoundReadPort {
    private final RoundReadMapper rounds;
    private final RoundConverter converter;

    public RoundReadPortImpl(RoundReadMapper rounds, RoundConverter converter) {
        this.rounds = rounds;
        this.converter = converter;
    }

    @Override
    public Optional<RoundSnapshot> findById(String roundId) {
        return Optional.ofNullable(converter.toSnapshot(rounds.selectRound(roundId)));
    }

    @Override
    public Optional<RoundSnapshot> findPreviousQuestionnaire(String roomId, int number) {
        return Optional.ofNullable(converter.toSnapshot(rounds.selectPreviousQuestionnaire(roomId, number)));
    }

    @Override
    public Optional<RoundMemberRecord> findMember(String roundId, String userId) {
        return Optional.ofNullable(converter.toMember(rounds.selectMember(roundId, userId)));
    }
}
