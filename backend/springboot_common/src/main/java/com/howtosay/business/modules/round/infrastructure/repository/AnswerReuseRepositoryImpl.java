package com.howtosay.business.modules.round.infrastructure.repository;

import com.howtosay.business.modules.round.domain.repository.AnswerReuseRepository;
import com.howtosay.business.modules.round.infrastructure.mapper.RoundCommandMapper;
import java.util.Optional;
import org.springframework.stereotype.Repository;

@Repository
public class AnswerReuseRepositoryImpl implements AnswerReuseRepository {
    private final RoundCommandMapper rounds;

    public AnswerReuseRepositoryImpl(RoundCommandMapper rounds) {
        this.rounds = rounds;
    }

    @Override
    public void insert(String roomId, String userId, long membershipEpoch, String sourceRoundId, byte[] ciphertext) {
        if (rounds.insertReuse(roomId, userId, membershipEpoch, sourceRoundId, ciphertext) != 1) {
            throw new IllegalStateException("answer reuse insert failed");
        }
    }

    @Override
    public Optional<byte[]> findCiphertext(String roomId, String userId, long membershipEpoch, String sourceRoundId) {
        var row = rounds.selectReuseCiphertext(roomId, userId, membershipEpoch, sourceRoundId);
        return row == null ? Optional.empty() : Optional.ofNullable(row.ciphertext);
    }

    @Override
    public void deletePreviousForUser(String roomId, String userId, long membershipEpoch, String keepRoundId) {
        rounds.deletePreviousReuseForUser(roomId, userId, membershipEpoch, keepRoundId);
    }

    @Override
    public void deletePreviousForRoom(String roomId, String keepRoundId) {
        rounds.deletePreviousReuseForRoom(roomId, keepRoundId);
    }
}
