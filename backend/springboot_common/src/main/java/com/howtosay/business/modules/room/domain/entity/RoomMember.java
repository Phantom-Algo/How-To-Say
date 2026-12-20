package com.howtosay.business.modules.room.domain.entity;

import java.time.Instant;

public record RoomMember(String roomId, String userId, long membershipEpoch,
                         long joinedAfterSeq, Instant leftAt) {}
