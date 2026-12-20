package com.howtosay.business;

import com.howtosay.business.common.error.BusinessException;
import com.howtosay.business.common.error.ErrorCodeEnum;
import com.howtosay.business.common.utils.IdUtils;
import com.howtosay.business.modules.room.app.cmd.RoomCommandService;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/hts_business_test?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true",
        "spring.flyway.enabled=true",
        "agent.mode=stub",
        "JWT_SECRET=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "ANSWER_REUSE_KEY=BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=",
        "hts.decision.scheduler.enabled=false"
})
class D10CodeCollisionIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired RoomCommandService roomCommands;

    record TestUser(String id, String username) {}

    @BeforeEach
    @AfterEach
    void cleanDatabase() {
        jdbc.execute("DELETE FROM join_requests");
        jdbc.execute("DELETE FROM answer_reuse");
        jdbc.execute("DELETE FROM answers");
        jdbc.execute("DELETE FROM ballots");
        jdbc.execute("DELETE FROM decision_jobs");
        jdbc.execute("DELETE FROM room_events");
        jdbc.execute("DELETE FROM round_members");
        jdbc.execute("DELETE FROM room_members");
        jdbc.execute("DELETE FROM rounds");
        jdbc.execute("DELETE FROM rooms");
        jdbc.execute("DELETE FROM users");
    }

    private TestUser user(String prefix) {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        String id = prefix + "-" + suffix;
        String username = "u" + suffix;
        jdbc.update("INSERT INTO users(id, username, password_hash) VALUES(?, ?, ?)", id, username, "hash");
        return new TestUser(id, username);
    }

    private String codeOf(String roomId) {
        return jdbc.queryForObject("SELECT code FROM rooms WHERE room_id = ?", String.class, roomId);
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    @Test
    void collisionRetriesWithFreshCodeWithoutPartialWrites() {
        TestUser first = user("first");
        TestUser second = user("second");

        try (MockedStatic<IdUtils> ids = Mockito.mockStatic(IdUtils.class, Mockito.CALLS_REAL_METHODS)) {
            ids.when(IdUtils::sixDigits).thenReturn("111111", "111111", "222222");

            String firstRoom = roomCommands.createRoom(first.id(), "先到先得");
            String retriedRoom = roomCommands.createRoom(second.id(), "碰撞重试");

            assertThat(codeOf(firstRoom)).isEqualTo("111111");
            assertThat(codeOf(retriedRoom)).isEqualTo("222222");
            assertThat(count("SELECT COUNT(*) FROM rooms")).isEqualTo(2);
            assertThat(count("SELECT COUNT(*) FROM room_members WHERE room_id = ?", retriedRoom)).isEqualTo(1);
            assertThat(count("SELECT COUNT(*) FROM room_members WHERE room_id = ? AND user_id = ? AND left_at IS NULL",
                    retriedRoom, second.id())).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT goal FROM rooms WHERE room_id = ?", String.class, retriedRoom))
                    .isEqualTo("碰撞重试");
            ids.verify(IdUtils::sixDigits, Mockito.times(3));
        }
    }

    @Test
    void collisionLimitFailsWithInternalAndLeavesNoRoomOrMember() {
        TestUser first = user("first");
        TestUser second = user("second");
        String existingRoom = roomCommands.createRoom(first.id(), "占用群码");
        String occupiedCode = codeOf(existingRoom);

        try (MockedStatic<IdUtils> ids = Mockito.mockStatic(IdUtils.class, Mockito.CALLS_REAL_METHODS)) {
            ids.when(IdUtils::sixDigits).thenReturn(occupiedCode);

            assertThatThrownBy(() -> roomCommands.createRoom(second.id(), "重试上限"))
                    .isInstanceOfSatisfying(BusinessException.class,
                            error -> assertThat(error.code()).isEqualTo(ErrorCodeEnum.INTERNAL));

            ids.verify(IdUtils::sixDigits, Mockito.times(10));
            assertThat(count("SELECT COUNT(*) FROM rooms")).isEqualTo(1);
            assertThat(count("SELECT COUNT(*) FROM room_members")).isEqualTo(1);
            assertThat(count("SELECT COUNT(*) FROM room_members WHERE user_id = ?", second.id())).isZero();
        }
    }

    @Test
    void expiredCodeIsClearedAndReassignedWithoutExtendingOldRoom() {
        TestUser first = user("first");
        TestUser second = user("second");
        TestUser joiner = user("joiner");
        String oldRoom = roomCommands.createRoom(first.id(), "旧群");
        String oldCode = codeOf(oldRoom);
        jdbc.update("UPDATE rooms SET code_expires_at = UTC_TIMESTAMP(6) - INTERVAL 1 SECOND WHERE room_id = ?",
                oldRoom);
        LocalDateTime expiredAt = jdbc.queryForObject(
                "SELECT code_expires_at FROM rooms WHERE room_id = ?", LocalDateTime.class, oldRoom);

        try (MockedStatic<IdUtils> ids = Mockito.mockStatic(IdUtils.class, Mockito.CALLS_REAL_METHODS)) {
            ids.when(IdUtils::sixDigits).thenReturn(oldCode, "999999");

            String newRoom = roomCommands.createRoom(second.id(), "复用过期码");

            assertThat(codeOf(newRoom)).isEqualTo(oldCode);
            assertThat(codeOf(oldRoom)).isNull();
            assertThat(jdbc.queryForObject("SELECT code_expires_at FROM rooms WHERE room_id = ?",
                    LocalDateTime.class, oldRoom)).isEqualTo(expiredAt);
            assertThat(jdbc.queryForObject(
                    "SELECT code_expires_at > UTC_TIMESTAMP(6) FROM rooms WHERE room_id = ?",
                    Boolean.class, newRoom)).isTrue();
            ids.verify(IdUtils::sixDigits, Mockito.times(1));

            assertThat(roomCommands.joinRoom(joiner.id(), oldCode)).isEqualTo(newRoom);
            assertThat(count("SELECT COUNT(*) FROM room_members WHERE room_id = ? AND user_id = ? AND left_at IS NULL",
                    newRoom, joiner.id())).isEqualTo(1);
            assertThat(count("SELECT COUNT(*) FROM room_members WHERE room_id = ? AND user_id = ?",
                    oldRoom, joiner.id())).isZero();
        }
    }
}
