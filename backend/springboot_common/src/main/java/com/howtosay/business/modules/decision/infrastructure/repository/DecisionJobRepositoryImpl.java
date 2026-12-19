package com.howtosay.business.modules.decision.infrastructure.repository;

import com.howtosay.business.common.error.BusinessException;
import com.howtosay.business.common.error.ErrorCodeEnum;
import com.howtosay.business.common.utils.IdUtils;
import com.howtosay.business.modules.decision.domain.repository.DecisionJobRepository;
import com.howtosay.business.modules.decision.domain.value.DecisionJobRecord;
import com.howtosay.business.modules.decision.infrastructure.dataobject.DecisionJobDO;
import com.howtosay.business.modules.decision.infrastructure.mapper.DecisionJobMapper;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;

@Repository
public class DecisionJobRepositoryImpl implements DecisionJobRepository {
    private final DecisionJobMapper jobs;

    public DecisionJobRepositoryImpl(DecisionJobMapper jobs) {
        this.jobs = jobs;
    }

    @Override
    public String enqueueInitial(String roundId) {
        String jobId = IdUtils.newId();
        if (jobs.insertInitial(jobId, roundId) != 1) {
            throw new IllegalStateException("decision job insert failed");
        }
        return jobId;
    }

    @Override
    public String enqueueRetry(String roundId) {
        String jobId = IdUtils.newId();
        try {
            if (jobs.insertRetry(jobId, roundId) != 1) {
                throw new IllegalStateException("decision retry insert failed");
            }
        } catch (DuplicateKeyException duplicate) {
            throw new BusinessException(ErrorCodeEnum.BAD_PHASE);
        }
        return jobId;
    }

    @Override
    public Optional<DecisionJobRecord> findClaimCandidate() {
        return Optional.ofNullable(jobs.selectClaimCandidate()).map(this::toRecord);
    }

    @Override
    public Optional<DecisionJobRecord> findById(String jobId) {
        return Optional.ofNullable(jobs.selectWithRoom(jobId)).map(this::toRecord);
    }

    @Override
    public Optional<DecisionJobRecord> lockById(String jobId) {
        return Optional.ofNullable(jobs.selectForUpdate(jobId)).map(this::toRecord);
    }

    @Override
    public boolean markRunning(String jobId, Instant leaseUntil) {
        return jobs.markRunning(jobId, toDb(leaseUntil)) == 1;
    }

    @Override
    public boolean markSucceeded(String jobId) {
        return jobs.markSucceeded(jobId) == 1;
    }

    @Override
    public boolean markFailed(String jobId, String errorCode) {
        return jobs.markFailed(jobId, errorCode) == 1;
    }

    @Override
    public void cancelPending(String jobId) {
        jobs.cancelPending(jobId);
    }

    @Override
    public List<DecisionJobRecord> findExpiredRunning(Instant now) {
        return jobs.selectExpiredRunning(toDb(now)).stream().map(this::toRecord).toList();
    }

    private DecisionJobRecord toRecord(DecisionJobDO row) {
        return new DecisionJobRecord(row.jobId, row.roundId, row.attempt == null ? 0 : row.attempt,
                row.status, fromDb(row.leaseUntil), row.errorCode, row.roomId);
    }

    private static LocalDateTime toDb(Instant value) {
        return value == null ? null : LocalDateTime.ofInstant(value, ZoneOffset.UTC);
    }

    private static Instant fromDb(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }
}
