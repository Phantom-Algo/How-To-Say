package com.howtosay.business.modules.room.domain.entity;

import com.howtosay.business.modules.round.enums.PhaseEnum;
import java.time.Instant;

public record JoinedRoom(String roomId, String goal, String ownerId, PhaseEnum phase,
                         Instant createdAt, Instant lastMessageAt) {}
