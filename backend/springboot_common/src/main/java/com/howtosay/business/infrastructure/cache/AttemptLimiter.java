package com.howtosay.business.infrastructure.cache;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.howtosay.business.common.error.BusinessException;
import com.howtosay.business.common.error.ErrorCodeEnum;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

@Component
public class AttemptLimiter {
    private static final DefaultRedisScript<Long> INCREMENT = new DefaultRedisScript<>("""
            local n = redis.call('incr', KEYS[1])
            if n == 1 then redis.call('expire', KEYS[1], 60) end
            return n
            """, Long.class);
    private final Cache<String, AtomicInteger> fallback = Caffeine.newBuilder()
            .maximumSize(10000).expireAfterWrite(Duration.ofMinutes(1)).build();
    private final StringRedisTemplate redis;

    public AttemptLimiter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public void check(String action, String account, String source) {
        count(action + ":source:", source, 120);
        count(action + ":account:", account, 10);
    }

    private void count(String scope, String value, int limit) {
        String id = Base64.getUrlEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));
        String key = "hts:limit:" + scope + id;
        long count;
        try {
            count = redis.execute(INCREMENT, List.of(key));
        } catch (DataAccessException ex) {
            count = fallback.get(key, ignored -> new AtomicInteger()).incrementAndGet();
        }
        if (count > limit) throw new BusinessException(ErrorCodeEnum.RATE_LIMITED);
    }
}
