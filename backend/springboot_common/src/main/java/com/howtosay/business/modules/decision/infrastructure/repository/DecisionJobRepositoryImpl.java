package com.howtosay.business.modules.decision.infrastructure.repository;

import com.howtosay.business.common.utils.IdUtils;
import com.howtosay.business.modules.decision.domain.repository.DecisionJobPort;
import com.howtosay.business.modules.decision.infrastructure.mapper.DecisionJobMapper;
import org.springframework.stereotype.Repository;

@Repository
public class DecisionJobRepositoryImpl implements DecisionJobPort {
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
}
