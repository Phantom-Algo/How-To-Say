package com.howtosay.business.modules.room.infrastructure.repository;

import com.howtosay.business.modules.room.domain.repository.RoomCleanupPort;
import com.howtosay.business.modules.room.infrastructure.mapper.RoomCleanupMapper;
import org.springframework.stereotype.Repository;

@Repository
public class RoomCleanupRepository implements RoomCleanupPort {
    private final RoomCleanupMapper cleanup;

    public RoomCleanupRepository(RoomCleanupMapper cleanup) {
        this.cleanup = cleanup;
    }

    @Override
    public void deleteUserCopies(String roomId, String userId) {
        cleanup.deleteUserReuse(roomId, userId);
    }

    @Override
    public void dissolveRoomData(String roomId) {
        cleanup.deleteRoomRequests(roomId);
        cleanup.cancelRoomJobs(roomId);
        cleanup.clearActiveJobs(roomId);
        cleanup.deleteRoomAnswers(roomId);
        cleanup.deleteRoomBallots(roomId);
        cleanup.deleteRoomReuse(roomId);
    }
}
