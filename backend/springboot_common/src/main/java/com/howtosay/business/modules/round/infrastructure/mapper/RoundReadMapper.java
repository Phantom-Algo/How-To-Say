package com.howtosay.business.modules.round.infrastructure.mapper;

import com.howtosay.business.modules.round.infrastructure.dataobject.RoundDO;
import com.howtosay.business.modules.round.infrastructure.dataobject.RoundMemberDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface RoundReadMapper {
    @Select("SELECT * FROM rounds WHERE id = #{roundId}")
    RoundDO selectRound(@Param("roundId") String roundId);

    @Select("SELECT * FROM rounds WHERE room_id = #{roomId} AND number = #{number}")
    RoundDO selectByRoomAndNumber(@Param("roomId") String roomId, @Param("number") int number);

    @Select("SELECT * FROM round_members WHERE round_id = #{roundId} AND user_id = #{userId}")
    RoundMemberDO selectMember(@Param("roundId") String roundId, @Param("userId") String userId);
}
