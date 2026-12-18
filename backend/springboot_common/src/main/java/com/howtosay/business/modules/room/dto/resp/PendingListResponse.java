package com.howtosay.business.modules.room.dto.resp;

import java.time.Instant;
import java.util.List;

public record PendingListResponse(List<Applicant> items) {
    public record Applicant(String requestId, String username, Instant createdAt) {}
}
