package com.howtosay.business.modules.room.infrastructure.repository;

import com.howtosay.business.common.error.BusinessException;
import com.howtosay.business.common.error.ErrorCodeEnum;
import com.howtosay.business.modules.room.domain.entity.JoinedRoom;
import com.howtosay.business.modules.room.domain.entity.Room;
import com.howtosay.business.modules.room.domain.repository.RoomRepository;
import com.howtosay.business.modules.room.infrastructure.converter.RoomConverter;
import com.howtosay.business.modules.room.infrastructure.mapper.RoomMapper;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Repository;

@Repository
public class RoomRepositoryImpl implements RoomRepository {
    private final RoomMapper rooms;

    public RoomRepositoryImpl(RoomMapper rooms) {
        this.rooms = rooms;
    }

    @Override
    public Optional<Room> findById(String roomId) {
        return Optional.ofNullable(RoomConverter.toDomain(rooms.selectById(roomId)));
    }

    @Override
    public Optional<Room> findByCode(String code) {
        return Optional.ofNullable(RoomConverter.toDomain(rooms.selectByCode(code)));
    }

    @Override
    public Optional<Room> lockById(String roomId) {
        return Optional.ofNullable(RoomConverter.toDomain(rooms.selectForUpdate(roomId)));
    }

    @Override
    public void insert(Room room) {
        if (rooms.insert(RoomConverter.toDo(room)) != 1) {
            throw new IllegalStateException("room insert failed");
        }
    }

    @Override
    public int clearExpiredCodes(Instant now) {
        return rooms.clearExpiredCodes(RoomConverter.toDb(now));
    }

    @Override
    public void updateGoal(String roomId, String goal) {
        if (rooms.updateGoal(roomId, goal) != 1) {
            throw new BusinessException(ErrorCodeEnum.NOT_FOUND);
        }
    }

    @Override
    public void updateNotice(String roomId, String notice) {
        rooms.updateNotice(roomId, notice);
    }

    @Override
    public void activateRound(String roomId, String roundId) {
        if (rooms.activateRound(roomId, roundId) != 1) {
            throw new BusinessException(ErrorCodeEnum.NOT_FOUND);
        }
    }

    @Override
    public void setSession(String roomId, String sessionId) {
        rooms.setSession(roomId, sessionId);
    }

    @Override
    public void publishHead(String roomId, String jobId) {
        rooms.publishHead(roomId, jobId);
    }

    @Override
    public void retireSession(Room room) {
        if (room.agentSessionId() != null) rooms.enqueueCleanup(room.agentSessionId());
    }

    @Override
    public List<String> pendingCleanup() {
        return rooms.pendingCleanup();
    }

    @Override
    public void finishCleanup(String sessionId) {
        rooms.finishCleanup(sessionId);
    }

    @Override
    public void bumpRevision(String roomId) {
        if (rooms.bumpRevision(roomId) != 1) {
            throw new BusinessException(ErrorCodeEnum.NOT_FOUND);
        }
    }

    @Override
    public void dissolve(String roomId, Instant now) {
        if (rooms.dissolve(roomId, RoomConverter.toDb(now)) != 1) {
            throw new BusinessException(ErrorCodeEnum.DISSOLVED);
        }
    }

    @Override
    public List<JoinedRoom> findJoinedRooms(String userId) {
        return rooms.selectJoinedRooms(userId).stream().map(RoomConverter::toDomain).toList();
    }
}
