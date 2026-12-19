package com.howtosay.business.modules.round.domain.repository;

import com.howtosay.business.modules.round.enums.ChoiceEnum;

public interface BallotRepository {
    void insert(String id, String roundId, ChoiceEnum choice);
    int count(String roundId, ChoiceEnum choice);
    void deleteByRound(String roundId);
}
