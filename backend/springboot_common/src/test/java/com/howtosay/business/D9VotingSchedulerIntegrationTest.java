package com.howtosay.business;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.howtosay.business.modules.room.app.cmd.RoomCommandService;
import com.howtosay.business.modules.round.app.cmd.RoundCommandService;
import com.howtosay.business.modules.round.assembler.RoundCommandAssembler;
import com.howtosay.business.modules.round.domain.value.Questionnaire;
import com.howtosay.business.modules.round.domain.value.Tally;
import com.howtosay.business.modules.round.dto.cmd.RoundCommand;
import com.howtosay.business.modules.round.dto.req.StartRoundRequest;
import com.howtosay.business.modules.round.enums.ChoiceEnum;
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
class D9VotingSchedulerIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired RoomCommandService roomCommands;
    @Autowired RoundCommandService roundCommands;
    @Autowired ObjectMapper json;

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

    private static void waitUntil(BooleanSupplier condition, long timeoutMs) throws InterruptedException {
        long deadline = System.nanoTime() + timeoutMs * 1_000_000L;
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) return;
            Thread.sleep(100);
        }
        if (!condition.getAsBoolean()) throw new AssertionError("condition not reached within " + timeoutMs + "ms");
    }

    private String phase(String roundId) {
        return jdbc.queryForObject("SELECT phase FROM rounds WHERE id = ?", String.class, roundId);
    }

    private Integer revision(String roomId) {
        return jdbc.queryForObject("SELECT revision FROM rooms WHERE room_id = ?", Integer.class, roomId);
    }

    private Long lastEventSeq(String roomId) {
        return jdbc.queryForObject("SELECT last_event_seq FROM rooms WHERE room_id = ?", Long.class, roomId);
    }

    private Integer eventCount(String roomId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM room_events WHERE room_id = ?", Integer.class, roomId);
    }

    @Test
    void schedulerAutoClosesExpiredVotingWithoutClientRequest() throws Exception {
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
                List.of(new Questionnaire.Entry("want", "清淡"), new Questionnaire.Entry("avoid", "")));
        roundCommands.endCollection(new RoundCommand(owner.id(), roomId, roundId));

        waitUntil(() -> "PUBLISHED".equals(phase(roundId)), 8000);
        assertThat(jdbc.queryForObject("SELECT proposal_json FROM rounds WHERE id = ?",
                String.class, roundId)).isNotNull();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM room_events WHERE room_id = ? AND round_id = ? AND kind = 'PUBLISHED'
                """, Integer.class, roomId, roundId)).isEqualTo(1);

        roundCommands.startVote(new RoundCommand(owner.id(), roomId, roundId), 60);
        roundCommands.castVote(new RoundCommand(b.id(), roomId, roundId), ChoiceEnum.YES);
        roundCommands.castVote(new RoundCommand(c.id(), roomId, roundId), ChoiceEnum.NO);
        int revisionBefore = revision(roomId);
        long seqBefore = lastEventSeq(roomId);
        jdbc.update("UPDATE rounds SET deadline_at = UTC_TIMESTAMP(6) - INTERVAL 1 SECOND WHERE id = ?", roundId);

        waitUntil(() -> "CLOSED".equals(phase(roundId)), 8000);

        Tally expected = Tally.settle(3, 1, 1);
        assertThat(expected.missed()).isEqualTo(1);
        assertThat(expected.passed()).isFalse();
        String tallyJson = jdbc.queryForObject("SELECT tally_json FROM rounds WHERE id = ?",
                String.class, roundId);
        assertThat(json.readValue(tallyJson, Tally.class)).isEqualTo(expected);
        assertThat(jdbc.queryForObject("SELECT closed_at FROM rounds WHERE id = ?",
                Object.class, roundId)).isNotNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ballots WHERE round_id = ?",
                Integer.class, roundId)).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM room_events WHERE room_id = ? AND round_id = ? AND kind = 'CLOSED'
                """, Integer.class, roomId, roundId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT tally_json FROM room_events WHERE room_id = ? AND round_id = ? AND kind = 'CLOSED'
                """, String.class, roomId, roundId)).isEqualTo(tallyJson);
        assertThat(revision(roomId)).isEqualTo(revisionBefore + 1);
        assertThat(lastEventSeq(roomId)).isEqualTo(seqBefore + 1);

        int eventsAfterClosed = eventCount(roomId);
        int revisionAfterClosed = revision(roomId);
        long seqAfterClosed = lastEventSeq(roomId);
        roundCommands.closeIfDue(roomId, roundId);
        roundCommands.closeIfDue(roomId, roundId);
        assertThat(eventCount(roomId)).isEqualTo(eventsAfterClosed);
        assertThat(revision(roomId)).isEqualTo(revisionAfterClosed);
        assertThat(lastEventSeq(roomId)).isEqualTo(seqAfterClosed);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM room_events WHERE room_id = ? AND round_id = ? AND kind = 'CLOSED'
                """, Integer.class, roomId, roundId)).isEqualTo(1);
    }
}
