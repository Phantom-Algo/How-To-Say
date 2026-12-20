package com.howtosay.business.modules.round.infrastructure.repository;

import com.howtosay.business.modules.round.domain.repository.BallotRepository;
import com.howtosay.business.modules.round.enums.ChoiceEnum;
import com.howtosay.business.modules.round.infrastructure.mapper.RoundCommandMapper;
import org.springframework.stereotype.Repository;

@Repository
public class BallotRepositoryImpl implements BallotRepository {
    private final RoundCommandMapper rounds;

    public BallotRepositoryImpl(RoundCommandMapper rounds) {
        this.rounds = rounds;
    }

    @Override
    public void insert(String id, String roundId, ChoiceEnum choice) {
        if (rounds.insertBallot(id, roundId, choice.name()) != 1) {
            throw new IllegalStateException("ballot insert failed");
        }
    }

    @Override
    public int count(String roundId, ChoiceEnum choice) {
        return rounds.countBallot(roundId, choice.name());
    }

    @Override
    public void deleteByRound(String roundId) {
        rounds.deleteBallots(roundId);
    }
}
