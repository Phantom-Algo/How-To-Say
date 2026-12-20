package com.howtosay.business.modules.round.infrastructure.mapper;

import com.howtosay.business.modules.round.infrastructure.dataobject.RoundDO;
import com.howtosay.business.modules.round.infrastructure.dataobject.RoundMemberDO;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface RoundReadMapper {
    @Select("SELECT * FROM rounds WHERE id = #{roundId}")
    RoundDO selectRound(@Param("roundId") String roundId);

    @Select("SELECT * FROM rounds WHERE room_id = #{roomId} AND number < #{number} "
            + "AND COALESCE(config_json->>'$.type', 'QUESTIONNAIRE') = 'QUESTIONNAIRE' ORDER BY number DESC LIMIT 1")
    RoundDO selectPreviousQuestionnaire(@Param("roomId") String roomId, @Param("number") int number);

    @Select("SELECT * FROM round_members WHERE round_id = #{roundId} AND user_id = #{userId}")
    RoundMemberDO selectMember(@Param("roundId") String roundId, @Param("userId") String userId);

    @Select("SELECT r.id AS id, r.room_id AS room_id FROM rooms m JOIN rounds r "
            + "ON r.id = m.current_round_id AND r.room_id = m.room_id "
            + "WHERE m.dissolved_at IS NULL AND r.phase IN ('COLLECTING','VOTING') "
            + "AND r.deadline_at IS NOT NULL AND r.deadline_at <= #{now} ORDER BY r.deadline_at ASC")
    List<RoundDO> selectDue(@Param("now") LocalDateTime now);
}
