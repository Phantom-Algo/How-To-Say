package com.howtosay.business.modules.room.infrastructure.mapper;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface RoomCleanupMapper {
    @Delete("DELETE FROM answer_reuse WHERE room_id = #{roomId} AND user_id = #{userId}")
    int deleteUserReuse(@Param("roomId") String roomId, @Param("userId") String userId);

    @Delete("DELETE FROM answer_reuse WHERE room_id = #{roomId}")
    int deleteRoomReuse(@Param("roomId") String roomId);

    @Delete("DELETE FROM join_requests WHERE room_id = #{roomId}")
    int deleteRoomRequests(@Param("roomId") String roomId);

    @Delete("DELETE FROM answers WHERE round_id IN (SELECT id FROM rounds WHERE room_id = #{roomId})")
    int deleteRoomAnswers(@Param("roomId") String roomId);

    @Delete("DELETE FROM ballots WHERE round_id IN (SELECT id FROM rounds WHERE room_id = #{roomId})")
    int deleteRoomBallots(@Param("roomId") String roomId);

    @Update("UPDATE decision_jobs SET status = 'CANCELLED' "
            + "WHERE round_id IN (SELECT id FROM rounds WHERE room_id = #{roomId}) "
            + "AND status IN ('PENDING', 'RUNNING')")
    int cancelRoomJobs(@Param("roomId") String roomId);

    @Update("UPDATE rounds SET active_job_id = NULL "
            + "WHERE room_id = #{roomId} AND active_job_id IS NOT NULL")
    int clearActiveJobs(@Param("roomId") String roomId);
}
