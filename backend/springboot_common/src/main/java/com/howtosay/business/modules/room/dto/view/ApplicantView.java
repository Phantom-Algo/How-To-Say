package com.howtosay.business.modules.room.dto.view;

import java.time.Instant;

public record ApplicantView(String requestId, String username, Instant createdAt) {}
