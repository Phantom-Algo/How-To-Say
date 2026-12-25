package com.howtosay.business.modules.room.infrastructure.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.howtosay.business.modules.room.infrastructure.dataobject.DirectoryRoomDO;
import com.howtosay.business.modules.room.infrastructure.dataobject.RoomDO;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface RoomMapper extends BaseMapper<RoomDO> {
    @Update("UPDATE rooms SET agent_session_id = #{sessionId}, agent_head_job_id = NULL WHERE room_id = #{roomId}")
    void setSession(@Param("roomId") String roomId, @Param("sessionId") String sessionId);

    @Update("UPDATE rooms SET agent_head_job_id = #{jobId}, revision = revision + 1 WHERE room_id = #{roomId}")
    void publishHead(@Param("roomId") String roomId, @Param("jobId") String jobId);

    @Insert("INSERT INTO agent_history_cleanup(session_id) VALUES(#{sessionId})")
    void enqueueCleanup(@Param("sessionId") String sessionId);

    @Select("SELECT session_id FROM agent_history_cleanup")
    List<String> pendingCleanup();

    @Delete("DELETE FROM agent_history_cleanup WHERE session_id = #{sessionId}")
    void finishCleanup(@Param("sessionId") String sessionId);

    @Select("SELECT * FROM rooms WHERE room_id = #{roomId} FOR UPDATE")
    RoomDO selectForUpdate(@Param("roomId") String roomId);

    @Select("SELECT * FROM rooms WHERE code = #{code}")
    RoomDO selectByCode(@Param("code") String code);

    @Update("UPDATE rooms SET code = NULL WHERE code IS NOT NULL AND code_expires_at <= #{now}")
    int clearExpiredCodes(@Param("now") LocalDateTime now);

    @Update("UPDATE rooms SET goal = #{goal}, revision = revision + 1 WHERE room_id = #{roomId}")
    int updateGoal(@Param("roomId") String roomId, @Param("goal") String goal);

    @Update("UPDATE rooms SET notice = #{notice}, notice_rev = notice_rev + 1 WHERE room_id = #{roomId}")
    void updateNotice(@Param("roomId") String roomId, @Param("notice") String notice);

    @Update("UPDATE rooms SET current_round_id = #{roundId}, revision = revision + 1 WHERE room_id = #{roomId}")
    int activateRound(@Param("roomId") String roomId, @Param("roundId") String roundId);

    @Update("UPDATE rooms SET revision = revision + 1 WHERE room_id = #{roomId}")
    int bumpRevision(@Param("roomId") String roomId);

    @Update("UPDATE rooms SET dissolved_at = #{now}, code = NULL, revision = revision + 1 "
            + "WHERE room_id = #{roomId} AND dissolved_at IS NULL")
    int dissolve(@Param("roomId") String roomId, @Param("now") LocalDateTime now);

    @Select("""
            SELECT r.room_id, r.goal, r.owner_id, rd.phase, r.created_at, e.created_at AS last_message_at
            FROM rooms r
            JOIN room_members m ON m.room_id = r.room_id AND m.user_id = #{userId} AND m.left_at IS NULL
            LEFT JOIN rounds rd ON rd.id = r.current_round_id
            LEFT JOIN room_events e ON e.room_id = r.room_id AND e.seq = r.last_event_seq
            WHERE r.dissolved_at IS NULL
            ORDER BY r.room_id
            """)
    List<DirectoryRoomDO> selectJoinedRooms(@Param("userId") String userId);
}
