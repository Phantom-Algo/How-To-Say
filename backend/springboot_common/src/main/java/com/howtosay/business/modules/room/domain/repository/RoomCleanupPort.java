package com.howtosay.business.modules.room.domain.repository;

public interface RoomCleanupPort {
    void deleteUserCopies(String roomId, String userId);
    void dissolveRoomData(String roomId);
}
