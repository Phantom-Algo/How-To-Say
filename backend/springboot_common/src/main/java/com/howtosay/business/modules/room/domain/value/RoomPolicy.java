package com.howtosay.business.modules.room.domain.value;

import com.howtosay.business.common.utils.TextUtils;
import java.time.Duration;
import java.time.Instant;

public final class RoomPolicy {
    public static final int MAX_MEMBERS = 200;
    public static final int MIN_ROUND_MEMBERS = 3;
    public static final Duration CODE_TTL = Duration.ofSeconds(300);

    private RoomPolicy() {}

    public static String goal(String value) {
        return TextUtils.requireLength("goal", TextUtils.trim(value), 1, 500);
    }

    public static boolean isCodeActive(Instant databaseNow, Instant expiresAt) {
        return databaseNow.isBefore(expiresAt);
    }
}
