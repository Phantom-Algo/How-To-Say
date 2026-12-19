package com.howtosay.business.modules.round.infrastructure.repository;

import com.howtosay.business.modules.round.domain.repository.AnswerRepository;
import com.howtosay.business.modules.round.infrastructure.mapper.RoundCommandMapper;
import org.springframework.stereotype.Repository;

@Repository
public class AnswerRepositoryImpl implements AnswerRepository {
    private final RoundCommandMapper rounds;

    public AnswerRepositoryImpl(RoundCommandMapper rounds) {
        this.rounds = rounds;
    }

    @Override
    public void insert(String id, String roundId, String entriesJson) {
        if (rounds.insertAnswer(id, roundId, entriesJson) != 1) {
            throw new IllegalStateException("answer insert failed");
        }
    }
}
