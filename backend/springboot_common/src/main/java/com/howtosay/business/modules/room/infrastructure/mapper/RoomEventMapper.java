package com.howtosay.business.modules.room.infrastructure.mapper;

import com.howtosay.business.modules.room.infrastructure.dataobject.RoomEventDO;
import java.util.List;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface RoomEventMapper {
    @Select("SELECT * FROM room_events WHERE room_id = #{roomId} AND seq > #{after} "
            + "ORDER BY seq ASC LIMIT #{limit}")
    List<RoomEventDO> selectAfter(@Param("roomId") String roomId, @Param("after") long after,
                                  @Param("limit") int limit);

    @Update("UPDATE rooms SET last_event_seq = last_event_seq + 1 WHERE room_id = #{roomId}")
    int incrementSeq(@Param("roomId") String roomId);

    @Select("SELECT last_event_seq FROM rooms WHERE room_id = #{roomId}")
    Long selectLastSeq(@Param("roomId") String roomId);

    @Insert("INSERT INTO room_events(room_id, seq, round_id, kind, created_at, text, proposal_json, tally_json) "
            + "VALUES(#{roomId}, #{row.seq}, #{row.roundId}, #{row.kind}, #{row.createdAt}, "
            + "#{row.text}, #{row.proposalJson}, #{row.tallyJson})")
    int insertEvent(@Param("roomId") String roomId, @Param("row") RoomEventDO row);
}
