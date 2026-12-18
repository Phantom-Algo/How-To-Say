package com.howtosay.business.modules.account.dto.resp;

import java.time.Instant;

public record SessionResponse(String accessToken, String userId, Instant expiresAt) {
    @Override public String toString() { return "SessionResponse[redacted]"; }
}
