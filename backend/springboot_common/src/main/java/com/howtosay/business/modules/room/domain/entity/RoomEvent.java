package com.howtosay.business.modules.room.domain.entity;

import com.howtosay.business.modules.room.enums.EventKindEnum;
import java.time.Instant;

public record RoomEvent(long seq, String roundId, EventKindEnum kind, Instant createdAt,
                        String text, String proposalJson, String tallyJson) {}
