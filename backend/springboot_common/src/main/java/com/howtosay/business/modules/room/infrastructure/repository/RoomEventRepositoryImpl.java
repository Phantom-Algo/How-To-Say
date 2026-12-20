package com.howtosay.business.modules.room.infrastructure.repository;

import com.howtosay.business.common.error.BusinessException;
import com.howtosay.business.common.error.ErrorCodeEnum;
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

    @Override
    public long nextSequence(String roomId) {
        if (events.incrementSeq(roomId) != 1) {
            throw new BusinessException(ErrorCodeEnum.NOT_FOUND);
        }
        Long seq = events.selectLastSeq(roomId);
        if (seq == null) throw new BusinessException(ErrorCodeEnum.NOT_FOUND);
        return seq;
    }

    @Override
    public void insert(String roomId, RoomEvent event) {
        if (events.insertEvent(roomId, RoomConverter.toDo(event)) != 1) {
            throw new IllegalStateException("event insert failed");
        }
    }
}
