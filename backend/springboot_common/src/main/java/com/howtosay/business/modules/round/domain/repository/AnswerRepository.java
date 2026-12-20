package com.howtosay.business.modules.round.domain.repository;

import com.howtosay.business.modules.round.domain.value.Questionnaire;
import java.util.List;

public interface AnswerRepository {
    void insert(String id, String roundId, String entriesJson);
    List<List<Questionnaire.Entry>> findEntriesByRound(String roundId);
    void deleteByRound(String roundId);
}
