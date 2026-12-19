package com.howtosay.business.modules.round.domain.repository;

public interface AnswerRepository {
    void insert(String id, String roundId, String entriesJson);
}
