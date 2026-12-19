package com.howtosay.business.modules.round.domain.repository;

import java.util.Optional;

public interface AnswerReuseRepository {
    void insert(String roomId, String userId, long membershipEpoch, String sourceRoundId, byte[] ciphertext);
    Optional<byte[]> findCiphertext(String roomId, String userId, long membershipEpoch, String sourceRoundId);
    void deletePreviousForUser(String roomId, String userId, long membershipEpoch, String keepRoundId);
    void deletePreviousForRoom(String roomId, String keepRoundId);
}
