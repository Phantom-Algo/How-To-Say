package com.howtosay.business.modules.room.domain.repository;

import com.howtosay.business.modules.room.domain.entity.JoinedRoom;
import com.howtosay.business.modules.room.domain.entity.Room;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface RoomRepository {
    Optional<Room> findById(String roomId);
    Optional<Room> findByCode(String code);
    Optional<Room> lockById(String roomId);
    void insert(Room room);
    int clearExpiredCodes(Instant now);
    void updateGoal(String roomId, String goal);
    void updateNotice(String roomId, String notice);
    void activateRound(String roomId, String roundId);
    void setSession(String roomId, String sessionId);
    void publishHead(String roomId, String jobId);
    void retireSession(Room room);
    List<String> pendingCleanup();
    void finishCleanup(String sessionId);
    void bumpRevision(String roomId);
    void dissolve(String roomId, Instant now);
    List<JoinedRoom> findJoinedRooms(String userId);
}
