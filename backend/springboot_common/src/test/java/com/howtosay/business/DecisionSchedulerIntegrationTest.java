package com.howtosay.business;

import com.howtosay.business.modules.room.app.cmd.RoomCommandService;
import com.howtosay.business.modules.room.app.query.RoomQueryService;
import com.howtosay.business.modules.room.dto.cmd.RoomCommand;
import com.howtosay.business.modules.room.dto.query.RoomQuery;
import com.howtosay.business.modules.round.app.cmd.RoundCommandService;
import com.howtosay.business.modules.round.assembler.RoundCommandAssembler;
import com.howtosay.business.modules.round.dto.cmd.RoundCommand;
import com.howtosay.business.modules.round.dto.req.StartRoundRequest;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/hts_business_test?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true",
        "spring.flyway.enabled=true",
        "agent.mode=stub",
        "JWT_SECRET=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "ANSWER_REUSE_KEY=BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=",
        "hts.decision.scheduler.enabled=true"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class DecisionSchedulerIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired RoomCommandService roomCommands;
    @Autowired RoomQueryService roomQueries;
    @Autowired RoundCommandService roundCommands;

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

    private String startRoomWithSubmission() {
        TestUser owner = user("owner");
        TestUser b = user("memberb");
        TestUser c = user("memberc");
        String roomId = roomCommands.createRoom(owner.id(), "今晚去哪吃");
        for (TestUser member : List.of(b, c)) {
            jdbc.update("INSERT INTO room_members(room_id, user_id, membership_epoch, joined_after_seq) "
                    + "VALUES(?, ?, 1, 0)", roomId, member.id());
        }
        var request = new StartRoundRequest(null, "今晚去哪吃",
                new StartRoundRequest.Config("提示", "公告",
                        List.of(new StartRoundRequest.Section("want", "想要的"),
                                new StartRoundRequest.Section("avoid", "不想要的")), 300));
        roundCommands.startRound(RoundCommandAssembler.start(owner.id(), roomId, request));
        String roundId = jdbc.queryForObject("SELECT current_round_id FROM rooms WHERE room_id = ?",
                String.class, roomId);
        roundCommands.submitAnswer(new RoundCommand(b.id(), roomId, roundId),
                List.of(new com.howtosay.business.modules.round.domain.value.Questionnaire.Entry("want", "清淡"),
                        new com.howtosay.business.modules.round.domain.value.Questionnaire.Entry("avoid", "")));
        return roomId + "|" + roundId + "|" + owner.id();
    }

    private static void waitUntil(BooleanSupplier condition, long timeoutMs) throws InterruptedException {
        long deadline = System.nanoTime() + timeoutMs * 1_000_000L;
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) return;
            Thread.sleep(100);
        }
        if (!condition.getAsBoolean()) throw new AssertionError("condition not reached within " + timeoutMs + "ms");
    }

    @Test
    void schedulerClosesDueCollectionAndAutoPublishesWithStub() throws Exception {
        String[] parts = startRoomWithSubmission().split("\\|");
        String roomId = parts[0];
        String roundId = parts[1];
        String ownerId = parts[2];
        roundCommands.endCollection(new RoundCommand(ownerId, roomId, roundId));

        waitUntil(() -> "PUBLISHED".equals(jdbc.queryForObject(
                "SELECT phase FROM rounds WHERE id = ?", String.class, roundId)), 8000);

        assertThat(jdbc.queryForObject("SELECT status FROM decision_jobs WHERE round_id = ? ORDER BY attempt DESC LIMIT 1",
                String.class, roundId)).isEqualTo("SUCCEEDED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM answers WHERE round_id = ?", Integer.class, roundId)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM room_events WHERE room_id = ? AND round_id = ? "
                + "AND kind = 'PUBLISHED'", Integer.class, roomId, roundId)).isEqualTo(1);
        var view = roomQueries.getRoom(new RoomQuery(ownerId, roomId));
        assertThat(view.shared().current().phase().name()).isEqualTo("PUBLISHED");
        assertThat(view.shared().current().proposal()).isNotNull();
        assertThat(view.shared().current().proposal().mode().name()).isEqualTo("DEMO");
    }

    @Test
    void schedulerClosesExpiredDeadlineWithoutClientRequest() throws Exception {
        String[] parts = startRoomWithSubmission().split("\\|");
        String roomId = parts[0];
        String roundId = parts[1];
        jdbc.update("UPDATE rounds SET deadline_at = UTC_TIMESTAMP(6) - INTERVAL 1 SECOND WHERE id = ?", roundId);

        waitUntil(() -> "PUBLISHED".equals(jdbc.queryForObject(
                "SELECT phase FROM rounds WHERE id = ?", String.class, roundId)), 8000);

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM room_events WHERE room_id = ? AND round_id = ? "
                + "AND kind = 'DECIDING'", Integer.class, roomId, roundId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM room_events WHERE room_id = ? AND round_id = ? "
                + "AND kind = 'PUBLISHED'", Integer.class, roomId, roundId)).isEqualTo(1);
    }
}
