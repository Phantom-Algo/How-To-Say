package com.howtosay.business.modules.round.infrastructure.repository;

import com.howtosay.business.common.error.BusinessException;
import com.howtosay.business.common.error.ErrorCodeEnum;
import com.howtosay.business.modules.round.domain.repository.RoundWorkRepository;
import com.howtosay.business.modules.round.domain.value.RoundInsert;
import com.howtosay.business.modules.round.domain.value.RoundSnapshot;
import com.howtosay.business.modules.round.enums.PhaseEnum;
import com.howtosay.business.modules.round.infrastructure.converter.RoundConverter;
import com.howtosay.business.modules.round.infrastructure.dataobject.RoundDO;
import com.howtosay.business.modules.round.infrastructure.mapper.RoundCommandMapper;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import org.springframework.stereotype.Repository;

@Repository
public class RoundWorkRepositoryImpl implements RoundWorkRepository {
    private final RoundCommandMapper rounds;
    private final RoundConverter converter;

    public RoundWorkRepositoryImpl(RoundCommandMapper rounds, RoundConverter converter) {
        this.rounds = rounds;
        this.converter = converter;
    }

    @Override
    public Optional<RoundSnapshot> lockById(String roomId, String roundId) {
        return Optional.ofNullable(converter.toSnapshot(rounds.selectForUpdate(roomId, roundId)));
    }

    @Override
    public void insert(RoundInsert insert) {
        var row = new RoundDO();
        row.id = insert.roundId();
        row.roomId = insert.roomId();
        row.number = insert.number();
        row.goal = insert.goal();
        row.configJson = insert.configJson();
        row.promptRev = insert.promptRev();
        row.noticeRev = insert.noticeRev();
        row.eligibleCount = insert.eligibleCount();
        row.phase = insert.phase().name();
        row.deadlineAt = toDb(insert.deadlineAt());
        if (rounds.insertRound(row) != 1) throw new IllegalStateException("round insert failed");
    }

    @Override
    public void updatePhase(String roundId, PhaseEnum phase) {
        if (rounds.updatePhase(roundId, phase.name()) != 1) {
            throw new BusinessException(ErrorCodeEnum.NOT_FOUND);
        }
    }

    @Override
    public void updateClosed(String roundId, PhaseEnum phase, Instant collectionClosedAt, String activeJobId) {
        if (rounds.updateClosed(roundId, phase.name(), toDb(collectionClosedAt), activeJobId) != 1) {
            throw new BusinessException(ErrorCodeEnum.NOT_FOUND);
        }
    }

    @Override
    public void startVote(String roundId, Instant deadlineAt) {
        if (rounds.startVote(roundId, toDb(deadlineAt)) != 1) {
            throw new BusinessException(ErrorCodeEnum.NOT_FOUND);
        }
    }

    @Override
    public void settleVote(String roundId, Instant closedAt, String tallyJson) {
        if (rounds.settleVote(roundId, toDb(closedAt), tallyJson) != 1) {
            throw new BusinessException(ErrorCodeEnum.NOT_FOUND);
        }
    }

    @Override
    public void markPublished(String roundId, String proposalJson) {
        if (rounds.markPublished(roundId, proposalJson) != 1) {
            throw new BusinessException(ErrorCodeEnum.NOT_FOUND);
        }
    }

    @Override
    public void markFailed(String roundId, String failure, boolean canRetry) {
        if (rounds.markFailed(roundId, failure, canRetry) != 1) {
            throw new BusinessException(ErrorCodeEnum.NOT_FOUND);
        }
    }

    @Override
    public void startRetry(String roundId, String jobId) {
        if (rounds.startRetry(roundId, jobId) != 1) {
            throw new BusinessException(ErrorCodeEnum.NOT_FOUND);
        }
    }

    private static LocalDateTime toDb(Instant value) {
        return value == null ? null : LocalDateTime.ofInstant(value, ZoneOffset.UTC);
    }
}
