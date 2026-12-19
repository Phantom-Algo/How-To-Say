package com.howtosay.business.modules.room.domain.repository;

import com.howtosay.business.modules.room.domain.entity.RoomEvent;
import java.util.List;

public interface RoomEventRepository {
    List<RoomEvent> findAfter(String roomId, long after, int limit);
    /** Must be called while holding the room row lock in the caller's transaction. */
    long nextSequence(String roomId);
    void insert(String roomId, RoomEvent event);
}
