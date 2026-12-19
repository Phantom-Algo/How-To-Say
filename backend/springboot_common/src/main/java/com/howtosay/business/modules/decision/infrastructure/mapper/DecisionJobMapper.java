package com.howtosay.business.modules.decision.infrastructure.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface DecisionJobMapper {
    @Insert("INSERT INTO decision_jobs(job_id, round_id, attempt, status) VALUES(#{jobId}, #{roundId}, 1, 'PENDING')")
    int insertInitial(@Param("jobId") String jobId, @Param("roundId") String roundId);
}
