package com.howtosay.business.modules.round.domain.repository;

public interface AnswerReuseRepository {
    void insert(String roomId, String userId, long membershipEpoch, String sourceRoundId, byte[] ciphertext);
    void deletePreviousForUser(String roomId, String userId, long membershipEpoch, String keepRoundId);
    void deletePreviousForRoom(String roomId, String keepRoundId);
}
