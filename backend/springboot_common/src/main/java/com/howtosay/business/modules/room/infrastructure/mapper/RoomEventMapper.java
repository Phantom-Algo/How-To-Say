package com.howtosay.business.modules.room.infrastructure.mapper;

import com.howtosay.business.modules.room.infrastructure.dataobject.RoomEventDO;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface RoomEventMapper {
    @Select("SELECT * FROM room_events WHERE room_id = #{roomId} AND seq > #{after} "
            + "ORDER BY seq ASC LIMIT #{limit}")
    List<RoomEventDO> selectAfter(@Param("roomId") String roomId, @Param("after") long after,
                                  @Param("limit") int limit);
}
