package com.howtosay.business.modules.room.domain.entity;

import com.howtosay.business.modules.room.enums.RequestStatusEnum;
import java.time.Instant;

public record JoinRequest(String requestId, String roomId, String userId,
                          Instant createdAt, RequestStatusEnum status) {}
