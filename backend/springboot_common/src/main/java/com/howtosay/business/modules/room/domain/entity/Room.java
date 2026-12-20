package com.howtosay.business.modules.room.domain.entity;

import java.time.Instant;

public record Room(String roomId, String ownerId, String goal, String code, Instant codeExpiresAt,
                   String currentRoundId, int revision, long lastEventSeq, Instant dissolvedAt,
                   String agentSessionId, String agentHeadJobId) {}
