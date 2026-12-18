package com.howtosay.business.common.utils;

import java.security.SecureRandom;
import java.util.Locale;
import java.util.UUID;

public final class IdUtils {
    private static final SecureRandom RANDOM = new SecureRandom();

    private IdUtils() {}

    public static String newId() {
        return UUID.randomUUID().toString();
    }

    public static String sixDigits() {
        return String.format(Locale.ROOT, "%06d", RANDOM.nextInt(1_000_000));
    }
}
