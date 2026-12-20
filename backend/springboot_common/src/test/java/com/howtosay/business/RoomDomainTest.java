package com.howtosay.business;

import com.howtosay.business.common.error.BusinessException;
import com.howtosay.business.common.error.ErrorCodeEnum;
import com.howtosay.business.modules.room.domain.value.RoomPolicy;
import com.howtosay.business.modules.room.infrastructure.converter.RoomConverter;
import java.time.Instant;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.*;

class RoomDomainTest {
    @Test
    void goalIsTrimmedAndCountedInCodePoints() {
        assertThat(RoomPolicy.goal("  今晚去哪吃  ")).isEqualTo("今晚去哪吃");
        assertThat(RoomPolicy.goal("🌙".repeat(500))).isEqualTo("🌙".repeat(500));
        for (String invalid : new String[]{"", "   ", "a".repeat(501), "🌙".repeat(501)}) {
            assertThatThrownBy(() -> RoomPolicy.goal(invalid))
                    .isInstanceOfSatisfying(BusinessException.class, error -> {
                        assertThat(error.code()).isEqualTo(ErrorCodeEnum.INVALID_INPUT);
                        assertThat(error.field()).isEqualTo("goal");
                    });
        }
    }

    @Test
    void codeIsActiveStrictlyBeforeExpiry() {
        Instant expires = Instant.parse("2026-12-19T10:00:00Z");
        assertThat(RoomPolicy.isCodeActive(expires.minusMillis(1), expires)).isTrue();
        assertThat(RoomPolicy.isCodeActive(expires, expires)).isFalse();
        assertThat(RoomPolicy.isCodeActive(expires.plusMillis(1), expires)).isFalse();
    }

    @Test
    void databaseTimeConversionIsUtcAndKeepsMicroseconds() {
        Instant value = Instant.parse("2026-12-19T10:11:12.123456Z");
        LocalDateTime db = RoomConverter.toDb(value);
        assertThat(db).isEqualTo(LocalDateTime.of(2026, 12, 19, 10, 11, 12, 123456000));
        assertThat(RoomConverter.fromDb(db)).isEqualTo(value);
        assertThat(RoomConverter.toDb(null)).isNull();
        assertThat(RoomConverter.fromDb(null)).isNull();
    }
}
