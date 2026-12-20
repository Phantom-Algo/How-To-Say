package com.howtosay.business;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.howtosay.business.common.error.BusinessException;
import com.howtosay.business.common.error.ErrorCodeEnum;
import com.howtosay.business.infrastructure.db.DatabaseClock;
import com.howtosay.business.modules.decision.app.cmd.DecisionJobService;
import com.howtosay.business.modules.decision.domain.value.DecisionInput;
import com.howtosay.business.modules.decision.domain.value.Proposal;
import com.howtosay.business.modules.decision.enums.ModeEnum;
import com.howtosay.business.modules.room.app.cmd.RoomCommandService;
import com.howtosay.business.modules.room.dto.cmd.RoomCommand;
import com.howtosay.business.modules.round.app.cmd.RoundCommandService;
import com.howtosay.business.modules.round.assembler.RoundCommandAssembler;
import com.howtosay.business.modules.round.domain.value.Questionnaire;
import com.howtosay.business.modules.round.domain.value.Tally;
import com.howtosay.business.modules.round.dto.cmd.RoundCommand;
import com.howtosay.business.modules.round.dto.req.StartRoundRequest;
import com.howtosay.business.modules.round.enums.ChoiceEnum;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/hts_business_test?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true",
        "spring.flyway.enabled=true",
        "agent.mode=stub",
        "JWT_SECRET=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "ANSWER_REUSE_KEY=BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=",
        "hts.decision.scheduler.enabled=false"
})
class D10DeadlineMicroBoundaryIntegrationTest {
    /** Microsecond-exact fixed database time; 1µs is the smallest DATETIME(6) step. */
    private static final Instant T = Instant.parse("2030-01-15T08:30:45.654321Z");

    @Autowired JdbcTemplate jdbc;
    @Autowired RoomCommandService roomCommands;
    @Autowired RoundCommandService roundCommands;
    @Autowired DecisionJobService jobs;
    @Autowired ObjectMapper json;
    @MockitoBean DatabaseClock clock;

    record TestUser(String id, String username) {}
    record Fixture(TestUser owner, TestUser b, TestUser c, String roomId, String roundId) {}
    record VotingFixture(TestUser owner, TestUser b, TestUser c, String roomId, String roundId) {}

    @BeforeEach
    void prepare() {
        cleanDatabase();
        when(clock.now()).thenReturn(T);
    }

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

    private Fixture threePersonRoom() {
        TestUser owner = user("owner");
        TestUser b = user("memberb");
        TestUser c = user("memberc");
        String roomId = roomCommands.createRoom(owner.id(), "今晚去哪吃");
        String code = jdbc.queryForObject("SELECT code FROM rooms WHERE room_id = ?", String.class, roomId);
        roomCommands.joinRoom(b.id(), code);
        roomCommands.joinRoom(c.id(), code);
        var request = new StartRoundRequest(null, "今晚去哪吃",
                new StartRoundRequest.Config("", "",
                        List.of(new StartRoundRequest.Section("want", "想要的"),
                                new StartRoundRequest.Section("avoid", "不想要的")), 300));
        roundCommands.startRound(RoundCommandAssembler.start(owner.id(), roomId, request));
        String roundId = currentRoundId(roomId);
        return new Fixture(owner, b, c, roomId, roundId);
    }

    private VotingFixture votingRoom() {
        Fixture f = threePersonRoom();
        roundCommands.submitAnswer(new RoundCommand(f.b().id(), f.roomId(), f.roundId()), entries("清淡", ""));
        roundCommands.endCollection(new RoundCommand(f.owner().id(), f.roomId(), f.roundId()));
        String jobId = activeJobId(f.roundId());
        assertThat(jobId).isNotBlank();
        DecisionInput input = jobs.claimNext().orElseThrow();
        assertThat(input.jobId()).isEqualTo(jobId);
        jobs.complete(jobId, proposal("去食堂"));
        assertThat(phase(f.roundId())).isEqualTo("PUBLISHED");
        roundCommands.startVote(new RoundCommand(f.owner().id(), f.roomId(), f.roundId()), 60);
        assertThat(phase(f.roundId())).isEqualTo("VOTING");
        return new VotingFixture(f.owner(), f.b(), f.c(), f.roomId(), f.roundId());
    }

    private List<Questionnaire.Entry> entries(String want, String avoid) {
        return List.of(new Questionnaire.Entry("want", want), new Questionnaire.Entry("avoid", avoid));
    }

    private Proposal proposal(String title) {
        return new Proposal(title, "行动", List.of("理由"),
                List.of(new Proposal.Evidence("group", "事实", Instant.parse("2026-12-20T00:00:00Z"))),
                List.of(), ModeEnum.LIVE, List.of());
    }

    private String currentRoundId(String roomId) {
        return jdbc.queryForObject("SELECT current_round_id FROM rooms WHERE room_id = ?", String.class, roomId);
    }

    private void setDeadline(String roundId, Instant deadline) {
        jdbc.update("UPDATE rounds SET deadline_at = ? WHERE id = ?",
                LocalDateTime.ofInstant(deadline, ZoneOffset.UTC), roundId);
    }

    private Instant deadlineOf(String roundId) {
        LocalDateTime value = jdbc.queryForObject("SELECT deadline_at FROM rounds WHERE id = ?",
                LocalDateTime.class, roundId);
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    private Instant collectionClosedAt(String roundId) {
        LocalDateTime value = jdbc.queryForObject("SELECT collection_closed_at FROM rounds WHERE id = ?",
                LocalDateTime.class, roundId);
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    private Instant closedAt(String roundId) {
        LocalDateTime value = jdbc.queryForObject("SELECT closed_at FROM rounds WHERE id = ?",
                LocalDateTime.class, roundId);
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    private String phase(String roundId) {
        return jdbc.queryForObject("SELECT phase FROM rounds WHERE id = ?", String.class, roundId);
    }

    private String activeJobId(String roundId) {
        return jdbc.queryForObject("SELECT active_job_id FROM rounds WHERE id = ?", String.class, roundId);
    }

    private Integer revision(String roomId) {
        return jdbc.queryForObject("SELECT revision FROM rooms WHERE room_id = ?", Integer.class, roomId);
    }

    private Long lastEventSeq(String roomId) {
        return jdbc.queryForObject("SELECT last_event_seq FROM rooms WHERE room_id = ?", Long.class, roomId);
    }

    private Integer answerCount(String roundId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM answers WHERE round_id = ?", Integer.class, roundId);
    }

    private List<String> eventKinds(String roomId, String roundId) {
        return jdbc.queryForList("SELECT kind FROM room_events WHERE room_id = ? AND round_id = ? ORDER BY seq",
                String.class, roomId, roundId);
    }

    private void assertBusiness(Runnable action, ErrorCodeEnum code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.code()).isEqualTo(code));
    }

    @Test
    void submitAcceptedOneMicrosecondBeforeDeadline() {
        Fixture f = threePersonRoom();
        Instant deadline = T.plus(1, ChronoUnit.MICROS);
        setDeadline(f.roundId(), deadline);
        int revisionBefore = revision(f.roomId());
        long seqBefore = lastEventSeq(f.roomId());

        roundCommands.submitAnswer(new RoundCommand(f.b().id(), f.roomId(), f.roundId()), entries("清淡", ""));

        assertThat(deadlineOf(f.roundId())).isEqualTo(deadline);
        assertThat(phase(f.roundId())).isEqualTo("COLLECTING");
        assertThat(answerCount(f.roundId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM round_members WHERE round_id = ? AND user_id = ? AND submitted = TRUE
                """, Integer.class, f.roundId(), f.b().id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT entries_json FROM answers WHERE round_id = ?",
                String.class, f.roundId())).contains("清淡");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM answer_reuse WHERE room_id = ? AND user_id = ?",
                Integer.class, f.roomId(), f.b().id())).isEqualTo(1);
        assertThat(revision(f.roomId())).isEqualTo(revisionBefore);
        assertThat(lastEventSeq(f.roomId())).isEqualTo(seqBefore);
        assertThat(eventKinds(f.roomId(), f.roundId())).containsExactly("COLLECTING");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM decision_jobs WHERE round_id = ?",
                Integer.class, f.roundId())).isZero();
    }

    @Test
    void submitRejectedExactlyAtDeadlineClosesEmpty() {
        Fixture f = threePersonRoom();
        setDeadline(f.roundId(), T);
        int revisionBefore = revision(f.roomId());
        long seqBefore = lastEventSeq(f.roomId());

        assertBusiness(() -> roundCommands.submitAnswer(
                new RoundCommand(f.b().id(), f.roomId(), f.roundId()), entries("清淡", "")),
                ErrorCodeEnum.DEADLINE_PASSED);

        assertThat(deadlineOf(f.roundId())).isEqualTo(T);
        assertThat(phase(f.roundId())).isEqualTo("EMPTY");
        assertThat(collectionClosedAt(f.roundId())).isNull();
        assertThat(activeJobId(f.roundId())).isNull();
        assertThat(answerCount(f.roundId())).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM round_members WHERE round_id = ? AND submitted = TRUE
                """, Integer.class, f.roundId())).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM decision_jobs WHERE round_id = ?",
                Integer.class, f.roundId())).isZero();
        assertThat(revision(f.roomId())).isEqualTo(revisionBefore + 1);
        assertThat(lastEventSeq(f.roomId())).isEqualTo(seqBefore + 1);
        assertThat(eventKinds(f.roomId(), f.roundId())).containsExactly("COLLECTING", "EMPTY");
    }

    @Test
    void submitRejectedExactlyAtDeadlineWithExistingSubmissionEntersDeciding() {
        Fixture f = threePersonRoom();
        roundCommands.submitAnswer(new RoundCommand(f.b().id(), f.roomId(), f.roundId()), entries("清淡", ""));
        setDeadline(f.roundId(), T);
        int revisionBefore = revision(f.roomId());
        long seqBefore = lastEventSeq(f.roomId());

        assertBusiness(() -> roundCommands.submitAnswer(
                new RoundCommand(f.c().id(), f.roomId(), f.roundId()), entries("", "辣")),
                ErrorCodeEnum.DEADLINE_PASSED);

        assertThat(deadlineOf(f.roundId())).isEqualTo(T);
        assertThat(phase(f.roundId())).isEqualTo("DECIDING");
        assertThat(collectionClosedAt(f.roundId())).isEqualTo(T);
        String jobId = activeJobId(f.roundId());
        assertThat(jobId).isNotBlank();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM decision_jobs WHERE job_id = ? AND round_id = ? AND attempt = 1 AND status = 'PENDING'
                """, Integer.class, jobId, f.roundId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM decision_jobs WHERE round_id = ?",
                Integer.class, f.roundId())).isEqualTo(1);
        assertThat(answerCount(f.roundId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM round_members WHERE round_id = ? AND submitted = TRUE
                """, Integer.class, f.roundId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM round_members WHERE round_id = ? AND user_id = ? AND submitted = TRUE
                """, Integer.class, f.roundId(), f.c().id())).isZero();
        assertThat(revision(f.roomId())).isEqualTo(revisionBefore + 1);
        assertThat(lastEventSeq(f.roomId())).isEqualTo(seqBefore + 1);
        assertThat(eventKinds(f.roomId(), f.roundId())).containsExactly("COLLECTING", "DECIDING");
    }

    @Test
    void submitRejectedOneMicrosecondAfterDeadlineClosesRound() {
        Fixture f = threePersonRoom();
        roundCommands.submitAnswer(new RoundCommand(f.b().id(), f.roomId(), f.roundId()), entries("清淡", ""));
        Instant deadline = T.minus(1, ChronoUnit.MICROS);
        setDeadline(f.roundId(), deadline);
        int revisionBefore = revision(f.roomId());
        long seqBefore = lastEventSeq(f.roomId());

        assertBusiness(() -> roundCommands.submitAnswer(
                new RoundCommand(f.c().id(), f.roomId(), f.roundId()), entries("", "辣")),
                ErrorCodeEnum.DEADLINE_PASSED);

        assertThat(deadlineOf(f.roundId())).isEqualTo(deadline);
        assertThat(phase(f.roundId())).isEqualTo("DECIDING");
        assertThat(collectionClosedAt(f.roundId())).isEqualTo(T);
        assertThat(activeJobId(f.roundId())).isNotBlank();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM decision_jobs WHERE round_id = ?",
                Integer.class, f.roundId())).isEqualTo(1);
        assertThat(answerCount(f.roundId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM round_members WHERE round_id = ? AND submitted = TRUE
                """, Integer.class, f.roundId())).isEqualTo(1);
        assertThat(revision(f.roomId())).isEqualTo(revisionBefore + 1);
        assertThat(lastEventSeq(f.roomId())).isEqualTo(seqBefore + 1);
        assertThat(eventKinds(f.roomId(), f.roundId())).containsExactly("COLLECTING", "DECIDING");
    }

    @Test
    void castVoteAcceptedOneMicrosecondBeforeDeadline() {
        VotingFixture v = votingRoom();
        Instant deadline = T.plus(1, ChronoUnit.MICROS);
        setDeadline(v.roundId(), deadline);
        int revisionBefore = revision(v.roomId());
        long seqBefore = lastEventSeq(v.roomId());

        roundCommands.castVote(new RoundCommand(v.b().id(), v.roomId(), v.roundId()), ChoiceEnum.YES);

        assertThat(deadlineOf(v.roundId())).isEqualTo(deadline);
        assertThat(phase(v.roundId())).isEqualTo("VOTING");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM round_members WHERE round_id = ? AND user_id = ? AND voted = TRUE
                """, Integer.class, v.roundId(), v.b().id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ballots WHERE round_id = ?",
                Integer.class, v.roundId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT choice FROM ballots WHERE round_id = ?",
                String.class, v.roundId())).isEqualTo("YES");
        assertThat(revision(v.roomId())).isEqualTo(revisionBefore);
        assertThat(lastEventSeq(v.roomId())).isEqualTo(seqBefore);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM room_events WHERE room_id = ? AND round_id = ? AND kind = 'CLOSED'
                """, Integer.class, v.roomId(), v.roundId())).isZero();
    }

    @Test
    void castVoteRejectedExactlyAtDeadlineSettlesClosed() throws Exception {
        VotingFixture v = votingRoom();
        setDeadline(v.roundId(), T);
        int revisionBefore = revision(v.roomId());
        long seqBefore = lastEventSeq(v.roomId());

        assertBusiness(() -> roundCommands.castVote(
                new RoundCommand(v.b().id(), v.roomId(), v.roundId()), ChoiceEnum.YES),
                ErrorCodeEnum.DEADLINE_PASSED);

        assertThat(phase(v.roundId())).isEqualTo("CLOSED");
        assertThat(closedAt(v.roundId())).isEqualTo(T);
        String tallyJson = jdbc.queryForObject("SELECT tally_json FROM rounds WHERE id = ?",
                String.class, v.roundId());
        assertThat(json.readValue(tallyJson, Tally.class)).isEqualTo(Tally.settle(3, 0, 0));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ballots WHERE round_id = ?",
                Integer.class, v.roundId())).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM round_members WHERE round_id = ? AND voted = TRUE
                """, Integer.class, v.roundId())).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM room_events WHERE room_id = ? AND round_id = ? AND kind = 'CLOSED'
                """, Integer.class, v.roomId(), v.roundId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT text FROM room_events WHERE room_id = ? AND round_id = ? AND kind = 'CLOSED'
                """, String.class, v.roomId(), v.roundId())).isEqualTo("表决已结束，提案未通过");
        assertThat(jdbc.queryForObject("""
                SELECT tally_json FROM room_events WHERE room_id = ? AND round_id = ? AND kind = 'CLOSED'
                """, String.class, v.roomId(), v.roundId())).isEqualTo(tallyJson);
        assertThat(revision(v.roomId())).isEqualTo(revisionBefore + 1);
        assertThat(lastEventSeq(v.roomId())).isEqualTo(seqBefore + 1);

        assertBusiness(() -> roundCommands.castVote(
                new RoundCommand(v.b().id(), v.roomId(), v.roundId()), ChoiceEnum.YES),
                ErrorCodeEnum.BAD_PHASE);
    }

    @Test
    void castVoteRejectedOneMicrosecondAfterDeadlineSettlesClosed() throws Exception {
        VotingFixture v = votingRoom();
        Instant deadline = T.minus(1, ChronoUnit.MICROS);
        setDeadline(v.roundId(), deadline);
        int revisionBefore = revision(v.roomId());
        long seqBefore = lastEventSeq(v.roomId());

        assertBusiness(() -> roundCommands.castVote(
                new RoundCommand(v.c().id(), v.roomId(), v.roundId()), ChoiceEnum.NO),
                ErrorCodeEnum.DEADLINE_PASSED);

        assertThat(deadlineOf(v.roundId())).isEqualTo(deadline);
        assertThat(phase(v.roundId())).isEqualTo("CLOSED");
        assertThat(closedAt(v.roundId())).isEqualTo(T);
        String tallyJson = jdbc.queryForObject("SELECT tally_json FROM rounds WHERE id = ?",
                String.class, v.roundId());
        assertThat(json.readValue(tallyJson, Tally.class)).isEqualTo(Tally.settle(3, 0, 0));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ballots WHERE round_id = ?",
                Integer.class, v.roundId())).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM round_members WHERE round_id = ? AND voted = TRUE
                """, Integer.class, v.roundId())).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM room_events WHERE room_id = ? AND round_id = ? AND kind = 'CLOSED'
                """, Integer.class, v.roomId(), v.roundId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT tally_json FROM room_events WHERE room_id = ? AND round_id = ? AND kind = 'CLOSED'
                """, String.class, v.roomId(), v.roundId())).isEqualTo(tallyJson);
        assertThat(revision(v.roomId())).isEqualTo(revisionBefore + 1);
        assertThat(lastEventSeq(v.roomId())).isEqualTo(seqBefore + 1);

        assertBusiness(() -> roundCommands.castVote(
                new RoundCommand(v.c().id(), v.roomId(), v.roundId()), ChoiceEnum.NO),
                ErrorCodeEnum.BAD_PHASE);
    }
}
