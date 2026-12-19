package com.howtosay.business.modules.round.infrastructure.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.howtosay.business.modules.round.domain.repository.AnswerRepository;
import com.howtosay.business.modules.round.domain.value.Questionnaire;
import com.howtosay.business.modules.round.infrastructure.mapper.RoundCommandMapper;
import java.util.List;
import org.springframework.stereotype.Repository;

@Repository
public class AnswerRepositoryImpl implements AnswerRepository {
    private final RoundCommandMapper rounds;
    private final ObjectMapper json;

    public AnswerRepositoryImpl(RoundCommandMapper rounds, ObjectMapper json) {
        this.rounds = rounds;
        this.json = json;
    }

    @Override
    public void insert(String id, String roundId, String entriesJson) {
        if (rounds.insertAnswer(id, roundId, entriesJson) != 1) {
            throw new IllegalStateException("answer insert failed");
        }
    }

    @Override
    public List<List<Questionnaire.Entry>> findEntriesByRound(String roundId) {
        return rounds.selectAnswerEntries(roundId).stream().map(this::parse).toList();
    }

    @Override
    public void deleteByRound(String roundId) {
        rounds.deleteAnswers(roundId);
    }

    private List<Questionnaire.Entry> parse(String value) {
        try {
            return json.readValue(value, new TypeReference<List<Questionnaire.Entry>>() {});
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("invalid answer entries", error);
        }
    }
}
