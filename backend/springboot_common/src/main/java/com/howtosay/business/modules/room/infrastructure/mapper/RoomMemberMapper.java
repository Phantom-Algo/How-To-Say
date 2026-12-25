package com.howtosay.business.modules.room.infrastructure.mapper;

import com.howtosay.business.modules.room.domain.entity.MemberProfile;
import com.howtosay.business.modules.room.infrastructure.dataobject.RoomMemberDO;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface RoomMemberMapper {
    @Select("SELECT * FROM room_members WHERE room_id = #{roomId} AND user_id = #{userId}")
    RoomMemberDO selectOne(@Param("roomId") String roomId, @Param("userId") String userId);

    @Select("""
            SELECT m.user_id, u.username
            FROM room_members m
            JOIN users u ON u.id = m.user_id
            JOIN rooms r ON r.room_id = m.room_id
            WHERE m.room_id = #{roomId} AND m.left_at IS NULL
            ORDER BY m.user_id = r.owner_id DESC, u.username
            """)
    List<MemberProfile> listActive(@Param("roomId") String roomId);

    @Select("SELECT COUNT(*) FROM room_members WHERE room_id = #{roomId} AND left_at IS NULL")
    int countActive(@Param("roomId") String roomId);

    @Insert("INSERT INTO room_members(room_id, user_id, membership_epoch, joined_after_seq, left_at) "
            + "VALUES(#{roomId}, #{userId}, #{membershipEpoch}, #{joinedAfterSeq}, #{leftAt})")
    int insertMember(RoomMemberDO row);

    @Update("UPDATE room_members SET left_at = NULL, membership_epoch = membership_epoch + 1, "
            + "joined_after_seq = #{joinedAfterSeq} WHERE room_id = #{roomId} AND user_id = #{userId}")
    int rejoin(@Param("roomId") String roomId, @Param("userId") String userId,
               @Param("joinedAfterSeq") long joinedAfterSeq);

    @Update("UPDATE room_members SET left_at = #{leftAt} "
            + "WHERE room_id = #{roomId} AND user_id = #{userId} AND left_at IS NULL")
    int leave(@Param("roomId") String roomId, @Param("userId") String userId,
              @Param("leftAt") LocalDateTime leftAt);
}
