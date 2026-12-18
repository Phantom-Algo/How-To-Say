package com.howtosay.business.modules.account.dto.result;

import java.time.Instant;

public record SessionResult(String accessToken, String userId, Instant expiresAt) {
    @Override public String toString() { return "SessionResult[redacted]"; }
}
