package com.howtosay.business.modules.room.infrastructure.repository;

import com.howtosay.business.modules.room.domain.entity.RoomEvent;
import com.howtosay.business.modules.room.domain.repository.RoomEventRepository;
import com.howtosay.business.modules.room.infrastructure.converter.RoomConverter;
import com.howtosay.business.modules.room.infrastructure.mapper.RoomEventMapper;
import java.util.List;
import org.springframework.stereotype.Repository;

@Repository
public class RoomEventRepositoryImpl implements RoomEventRepository {
    private final RoomEventMapper events;

    public RoomEventRepositoryImpl(RoomEventMapper events) {
        this.events = events;
    }

    @Override
    public List<RoomEvent> findAfter(String roomId, long after, int limit) {
        return events.selectAfter(roomId, after, limit).stream().map(RoomConverter::toDomain).toList();
    }
}
