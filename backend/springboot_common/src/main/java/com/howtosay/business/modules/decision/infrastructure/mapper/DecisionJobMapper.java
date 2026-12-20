package com.howtosay.business.modules.decision.infrastructure.mapper;

import com.howtosay.business.modules.decision.infrastructure.dataobject.DecisionJobDO;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface DecisionJobMapper {
    @Insert("INSERT INTO decision_jobs(job_id, round_id, attempt, status) VALUES(#{jobId}, #{roundId}, 1, 'PENDING')")
    int insertInitial(@Param("jobId") String jobId, @Param("roundId") String roundId);

    @Insert("INSERT INTO decision_jobs(job_id, round_id, attempt, status) VALUES(#{jobId}, #{roundId}, 2, 'PENDING')")
    int insertRetry(@Param("jobId") String jobId, @Param("roundId") String roundId);

    @Select("SELECT j.job_id, j.round_id, j.attempt, j.status, j.lease_until, j.error_code, r.room_id "
            + "FROM decision_jobs j JOIN rounds r ON r.id = j.round_id "
            + "JOIN rooms m ON m.current_round_id = r.id AND m.room_id = r.room_id "
            + "WHERE j.status = 'PENDING' AND r.phase = 'DECIDING' AND r.active_job_id = j.job_id "
            + "AND m.dissolved_at IS NULL ORDER BY j.job_id LIMIT 1")
    DecisionJobDO selectClaimCandidate();

    @Select("SELECT j.job_id, j.round_id, j.attempt, j.status, j.lease_until, j.error_code, r.room_id "
            + "FROM decision_jobs j JOIN rounds r ON r.id = j.round_id WHERE j.job_id = #{jobId}")
    DecisionJobDO selectWithRoom(@Param("jobId") String jobId);

    @Select("SELECT * FROM decision_jobs WHERE job_id = #{jobId} FOR UPDATE")
    DecisionJobDO selectForUpdate(@Param("jobId") String jobId);

    @Update("UPDATE decision_jobs SET status = 'RUNNING', lease_until = #{leaseUntil}, error_code = NULL "
            + "WHERE job_id = #{jobId} AND status = 'PENDING'")
    int markRunning(@Param("jobId") String jobId, @Param("leaseUntil") LocalDateTime leaseUntil);

    @Update("UPDATE decision_jobs SET status = 'SUCCEEDED', lease_until = NULL, error_code = NULL "
            + "WHERE job_id = #{jobId} AND status = 'RUNNING'")
    int markSucceeded(@Param("jobId") String jobId);

    @Update("UPDATE decision_jobs SET status = 'FAILED', error_code = #{errorCode}, lease_until = NULL "
            + "WHERE job_id = #{jobId} AND status = 'RUNNING'")
    int markFailed(@Param("jobId") String jobId, @Param("errorCode") String errorCode);

    @Update("UPDATE decision_jobs SET status = 'CANCELLED' WHERE job_id = #{jobId} AND status = 'PENDING'")
    int cancelPending(@Param("jobId") String jobId);

    @Select("SELECT * FROM decision_jobs WHERE status = 'RUNNING' AND lease_until IS NOT NULL "
            + "AND lease_until <= #{now} ORDER BY lease_until")
    List<DecisionJobDO> selectExpiredRunning(@Param("now") LocalDateTime now);
}
