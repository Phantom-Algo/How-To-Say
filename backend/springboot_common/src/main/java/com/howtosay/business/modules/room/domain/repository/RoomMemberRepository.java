package com.howtosay.business.modules.room.domain.repository;

import com.howtosay.business.modules.room.domain.entity.MemberProfile;
import com.howtosay.business.modules.room.domain.entity.RoomMember;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface RoomMemberRepository {
    Optional<RoomMember> find(String roomId, String userId);
    List<MemberProfile> listActive(String roomId);
    int countActive(String roomId);
    void insert(RoomMember member);
    void rejoin(String roomId, String userId, long joinedAfterSeq);
    void leave(String roomId, String userId, Instant leftAt);
}
