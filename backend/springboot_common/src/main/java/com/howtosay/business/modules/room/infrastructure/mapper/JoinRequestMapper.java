package com.howtosay.business.modules.room.infrastructure.mapper;

import com.howtosay.business.modules.room.infrastructure.dataobject.JoinRequestDO;
import com.howtosay.business.modules.room.infrastructure.dataobject.PendingApplicantDO;
import java.util.List;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface JoinRequestMapper {
    @Select("SELECT * FROM join_requests WHERE room_id = #{roomId} AND user_id = #{userId} AND status = 'PENDING'")
    JoinRequestDO selectPending(@Param("roomId") String roomId, @Param("userId") String userId);

    @Select("SELECT * FROM join_requests WHERE request_id = #{requestId}")
    JoinRequestDO selectById(@Param("requestId") String requestId);

    @Insert("INSERT INTO join_requests(request_id, room_id, user_id, created_at, status) "
            + "VALUES(#{requestId}, #{roomId}, #{userId}, #{createdAt}, 'PENDING')")
    int insertRequest(JoinRequestDO row);

    @Update("UPDATE join_requests SET status = #{status} WHERE request_id = #{requestId} AND status = 'PENDING'")
    int resolvePending(@Param("requestId") String requestId, @Param("status") String status);

    @Update("UPDATE join_requests SET status = 'APPROVED' "
            + "WHERE room_id = #{roomId} AND user_id = #{userId} AND status = 'PENDING'")
    int closePending(@Param("roomId") String roomId, @Param("userId") String userId);

    @Delete("DELETE FROM join_requests WHERE room_id = #{roomId}")
    int deleteByRoom(@Param("roomId") String roomId);

    @Select("""
            SELECT jr.request_id, u.username, jr.created_at
            FROM join_requests jr
            JOIN users u ON u.id = jr.user_id
            WHERE jr.room_id = #{roomId} AND jr.status = 'PENDING'
            ORDER BY jr.created_at ASC, jr.request_id ASC
            """)
    List<PendingApplicantDO> selectPendingApplicants(@Param("roomId") String roomId);

    @Select("SELECT * FROM join_requests WHERE user_id = #{userId} "
            + "ORDER BY room_id ASC, created_at DESC, request_id DESC")
    List<JoinRequestDO> selectByUser(@Param("userId") String userId);
}
