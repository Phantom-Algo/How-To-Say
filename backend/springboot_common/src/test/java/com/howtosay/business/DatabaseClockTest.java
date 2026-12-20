package com.howtosay.business;

import com.howtosay.business.infrastructure.db.DatabaseClock;
import java.time.Instant;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DatabaseClockTest {
    @Test
    void readsUtcTimestampFromDatabaseAndKeepsMicroseconds() {
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject("SELECT UTC_TIMESTAMP(6)", LocalDateTime.class))
                .thenReturn(LocalDateTime.of(2026, 12, 19, 10, 11, 12, 123456000));
        assertThat(new DatabaseClock(jdbc).now()).isEqualTo(Instant.parse("2026-12-19T10:11:12.123456Z"));
    }
}
