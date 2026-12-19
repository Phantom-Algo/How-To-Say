package com.howtosay.business;

import com.howtosay.business.common.error.BusinessException;
import com.howtosay.business.common.error.ErrorCodeEnum;
import com.howtosay.business.infrastructure.cache.AttemptLimiter;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import static org.assertj.core.api.Assertions.*;

class AttemptLimiterTest {
    private static final class FakeRedis extends StringRedisTemplate {
        private final Map<String, Long> counts = new ConcurrentHashMap<>();
        private final List<String> keys = new CopyOnWriteArrayList<>();
        private final boolean failing;

        private FakeRedis(boolean failing) {
            this.failing = failing;
        }

        @Override
        public <T> T execute(RedisScript<T> script, List<String> keys, Object... args) {
            if (failing) throw new DataAccessResourceFailureException("redis down");
            String key = keys.getFirst();
            this.keys.add(key);
            return cast(counts.merge(key, 1L, Long::sum));
        }

        @SuppressWarnings("unchecked")
        private static <T> T cast(Long value) {
            return (T) value;
        }
    }

    @Test
    void accountIsLimitedToTenAttemptsPerAction() {
        var limiter = new AttemptLimiter(new FakeRedis(false));
        for (int i = 0; i < 10; i++) limiter.check("login", "alice", "127.0.0.1");
        assertThatThrownBy(() -> limiter.check("login", "alice", "127.0.0.1"))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.code()).isEqualTo(ErrorCodeEnum.RATE_LIMITED));
    }

    @Test
    void sourceIsLimitedTo120AttemptsPerActionAcrossAccounts() {
        var limiter = new AttemptLimiter(new FakeRedis(false));
        for (int i = 0; i < 120; i++) limiter.check("login", "user-" + i, "10.0.0.8");
        assertThatThrownBy(() -> limiter.check("login", "user-120", "10.0.0.8"))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.code()).isEqualTo(ErrorCodeEnum.RATE_LIMITED));
    }

    @Test
    void actionsAreCountedSeparately() {
        var limiter = new AttemptLimiter(new FakeRedis(false));
        for (int i = 0; i < 10; i++) limiter.check("login", "alice", "127.0.0.1");
        assertThatThrownBy(() -> limiter.check("login", "alice", "127.0.0.1"))
                .isInstanceOf(BusinessException.class);
        assertThatCode(() -> limiter.check("join", "alice", "127.0.0.1")).doesNotThrowAnyException();
    }

    @Test
    void redisFailureFallsBackToInProcessCounting() {
        var limiter = new AttemptLimiter(new FakeRedis(true));
        for (int i = 0; i < 10; i++) limiter.check("login", "alice", "127.0.0.1");
        assertThatThrownBy(() -> limiter.check("login", "alice", "127.0.0.1"))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.code()).isEqualTo(ErrorCodeEnum.RATE_LIMITED));
    }

    @Test
    void redisKeysUseLimitPrefixAndDoNotExposeRawIdentity() {
        var redis = new FakeRedis(false);
        var limiter = new AttemptLimiter(redis);
        limiter.check("join", "alice", "10.0.0.8");
        assertThat(redis.keys).hasSize(2);
        assertThat(redis.keys).allMatch(key -> key.startsWith("hts:limit:join:"));
        assertThat(redis.keys).noneMatch(key -> key.contains("alice"));
        assertThat(redis.keys).noneMatch(key -> key.contains("10.0.0.8"));
    }
}
