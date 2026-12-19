package com.howtosay.business.modules.room.domain.repository;

import com.howtosay.business.modules.room.domain.entity.RoomEvent;
import java.util.List;

public interface RoomEventRepository {
    List<RoomEvent> findAfter(String roomId, long after, int limit);
}
