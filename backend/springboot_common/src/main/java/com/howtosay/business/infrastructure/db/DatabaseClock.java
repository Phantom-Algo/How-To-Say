package com.howtosay.business.infrastructure.db;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public record DatabaseClock(JdbcTemplate jdbc) {
    /** Read separately after locking the room and then the round in the same transaction. */
    public Instant now() {
        return jdbc.queryForObject("SELECT UTC_TIMESTAMP(6)", LocalDateTime.class).toInstant(ZoneOffset.UTC);
    }
}
