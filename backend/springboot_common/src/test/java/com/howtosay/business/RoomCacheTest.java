package com.howtosay.business;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.howtosay.business.modules.room.dto.view.RoomView;
import com.howtosay.business.modules.room.infrastructure.cache.RoomCache;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RoomCacheTest {
    @Test
    void redisFailureFallsBackToLoader() {
        var redis = mock(StringRedisTemplate.class);
        when(redis.opsForValue()).thenThrow(new DataAccessResourceFailureException("redis down"));
        var cache = new RoomCache(redis, new ObjectMapper());
        var shared = new RoomView.Shared("room-1", "目标", 2, 0, 0,
                Instant.parse("2026-12-19T10:05:00Z"), null);
        var calls = new AtomicInteger();
        var result = cache.readAuthorized("room-1", 0, () -> {
            calls.incrementAndGet();
            return shared;
        });
        assertThat(result).isSameAs(shared);
        assertThat(calls).hasValue(1);
    }
}
