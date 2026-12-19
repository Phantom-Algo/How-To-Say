package com.howtosay.business.modules.room.domain.entity;

import java.time.Instant;

public record PendingApplicant(String requestId, String username, Instant createdAt) {}
