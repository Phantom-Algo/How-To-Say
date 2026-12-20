package com.howtosay.business;

import com.howtosay.business.modules.decision.app.cmd.DecisionJobService;
import com.howtosay.business.modules.decision.domain.value.DecisionInput;
import com.howtosay.business.modules.decision.domain.value.Proposal;
import com.howtosay.business.modules.decision.enums.FailureEnum;
import com.howtosay.business.modules.decision.enums.ModeEnum;
import com.howtosay.business.modules.decision.error.DecisionException;
import com.howtosay.business.modules.room.app.cmd.RoomCommandService;
import com.howtosay.business.modules.round.app.cmd.RoundCommandService;
import com.howtosay.business.modules.round.assembler.RoundCommandAssembler;
import com.howtosay.business.modules.round.domain.value.Questionnaire;
import com.howtosay.business.modules.round.dto.cmd.RoundCommand;
import com.howtosay.business.modules.round.dto.req.StartRoundRequest;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/hts_business_test?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true",
        "spring.flyway.enabled=true",
        "agent.mode=stub",
        "JWT_SECRET=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "ANSWER_REUSE_KEY=BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=",
        "hts.decision.scheduler.enabled=false"
})
class D10ReopenStaleResultIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired RoomCommandService roomCommands;
    @Autowired RoundCommandService roundCommands;
    @Autowired DecisionJobService jobs;

    record TestUser(String id, String username) {}
    record Fixture(TestUser owner, TestUser b, TestUser c, String roomId, String roundId) {}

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

    private Fixture threePersonRoom() {
        TestUser owner = user("owner");
        TestUser b = user("memberb");
        TestUser c = user("memberc");
        String roomId = roomCommands.createRoom(owner.id(), "今晚去哪吃");
        for (TestUser member : List.of(b, c)) {
            jdbc.update("INSERT INTO room_members(room_id, user_id, membership_epoch, joined_after_seq) "
                    + "VALUES(?, ?, 1, 0)", roomId, member.id());
        }
        var request = new StartRoundRequest(null, "今晚去哪吃",
                new StartRoundRequest.Config("", "",
                        List.of(new StartRoundRequest.Section("want", "想要的"),
                                new StartRoundRequest.Section("avoid", "不想要的")), 300));
        roundCommands.startRound(RoundCommandAssembler.start(owner.id(), roomId, request));
        String roundId = currentRoundId(roomId);
        return new Fixture(owner, b, c, roomId, roundId);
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

    private String phase(String roundId) {
        return jdbc.queryForObject("SELECT phase FROM rounds WHERE id = ?", String.class, roundId);
    }

    private String failure(String roundId) {
        return jdbc.queryForObject("SELECT failure FROM rounds WHERE id = ?", String.class, roundId);
    }

    private Boolean canRetry(String roundId) {
        return jdbc.queryForObject("SELECT can_retry FROM rounds WHERE id = ?", Boolean.class, roundId);
    }

    private String activeJobId(String roundId) {
        return jdbc.queryForObject("SELECT active_job_id FROM rounds WHERE id = ?", String.class, roundId);
    }

    private String proposalJson(String roundId) {
        return jdbc.queryForObject("SELECT proposal_json FROM rounds WHERE id = ?", String.class, roundId);
    }

    private Object collectionClosedAt(String roundId) {
        return jdbc.queryForObject("SELECT collection_closed_at FROM rounds WHERE id = ?", Object.class, roundId);
    }

    private String jobStatus(String jobId) {
        return jdbc.queryForObject("SELECT status FROM decision_jobs WHERE job_id = ?", String.class, jobId);
    }

    private String jobError(String jobId) {
        return jdbc.queryForObject("SELECT error_code FROM decision_jobs WHERE job_id = ?", String.class, jobId);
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

    private Integer eventCount(String roomId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM room_events WHERE room_id = ?", Integer.class, roomId);
    }

    private Integer eventCount(String roomId, String roundId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM room_events WHERE room_id = ? AND round_id = ?",
                Integer.class, roomId, roundId);
    }

    private Integer eventCount(String roomId, String roundId, String kind) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM room_events WHERE room_id = ? AND round_id = ? AND kind = ?
                """, Integer.class, roomId, roundId, kind);
    }

    private String timeoutRound1(Fixture f, String round1) {
        roundCommands.submitAnswer(new RoundCommand(f.b().id(), f.roomId(), round1), entries("清淡", ""));
        roundCommands.endCollection(new RoundCommand(f.owner().id(), f.roomId(), round1));
        String job1 = activeJobId(round1);
        assertThat(job1).isNotBlank();
        DecisionInput claimed = jobs.claimNext().orElseThrow();
        assertThat(claimed.jobId()).isEqualTo(job1);
        assertThat(jobStatus(job1)).isEqualTo("RUNNING");
        jdbc.update("UPDATE decision_jobs SET lease_until = UTC_TIMESTAMP(6) - INTERVAL 1 SECOND WHERE job_id = ?",
                job1);
        jobs.expireLeases();
        assertThat(jobStatus(job1)).isEqualTo("FAILED");
        assertThat(jobError(job1)).isEqualTo("TIMEOUT");
        assertThat(phase(round1)).isEqualTo("FAILED");
        assertThat(failure(round1)).isEqualTo("TIMEOUT");
        assertThat(canRetry(round1)).isTrue();
        assertThat(activeJobId(round1)).isNull();
        assertThat(proposalJson(round1)).isNull();
        assertThat(answerCount(round1)).isEqualTo(1);
        assertThat(eventCount(f.roomId(), round1, "FAILED")).isEqualTo(1);
        return job1;
    }

    private String startRound2(Fixture f, String round1) {
        var next = new StartRoundRequest(round1, "今晚去哪吃",
                new StartRoundRequest.Config("", "",
                        List.of(new StartRoundRequest.Section("want", "想要的"),
                                new StartRoundRequest.Section("avoid", "不想要的")), 300));
        roundCommands.startRound(RoundCommandAssembler.start(f.owner().id(), f.roomId(), next));
        String round2 = currentRoundId(f.roomId());
        assertThat(round2).isNotEqualTo(round1);
        assertThat(jdbc.queryForObject("SELECT number FROM rounds WHERE id = ?", Integer.class, round2)).isEqualTo(2);
        assertThat(phase(round2)).isEqualTo("COLLECTING");
        return round2;
    }

    @Test
    void staleRound1CompleteAndFailAfterReopenAreIgnored() {
        Fixture f = threePersonRoom();
        String round1 = f.roundId();
        String job1 = timeoutRound1(f, round1);
        String round2 = startRound2(f, round1);

        assertThat(answerCount(round1)).isZero();
        assertThat(answerCount(round2)).isZero();
        int revisionBefore = revision(f.roomId());
        long seqBefore = lastEventSeq(f.roomId());
        int eventsBefore = eventCount(f.roomId());
        int round1EventsBefore = eventCount(f.roomId(), round1);
        int round2EventsBefore = eventCount(f.roomId(), round2);
        assertThat(round1EventsBefore).isEqualTo(3);
        assertThat(round2EventsBefore).isEqualTo(1);

        jobs.complete(job1, proposal("旧结果"));
        jobs.fail(job1, new DecisionException(FailureEnum.UPSTREAM, true));

        assertThat(phase(round1)).isEqualTo("FAILED");
        assertThat(failure(round1)).isEqualTo("TIMEOUT");
        assertThat(canRetry(round1)).isTrue();
        assertThat(proposalJson(round1)).isNull();
        assertThat(phase(round2)).isEqualTo("COLLECTING");
        assertThat(activeJobId(round2)).isNull();
        assertThat(proposalJson(round2)).isNull();
        assertThat(jobStatus(job1)).isEqualTo("FAILED");
        assertThat(jobError(job1)).isEqualTo("TIMEOUT");
        assertThat(revision(f.roomId())).isEqualTo(revisionBefore);
        assertThat(lastEventSeq(f.roomId())).isEqualTo(seqBefore);
        assertThat(eventCount(f.roomId())).isEqualTo(eventsBefore);
        assertThat(eventCount(f.roomId(), round1)).isEqualTo(round1EventsBefore);
        assertThat(eventCount(f.roomId(), round2)).isEqualTo(round2EventsBefore);
        assertThat(answerCount(round1)).isZero();
        assertThat(answerCount(round2)).isZero();
        assertThat(eventCount(f.roomId(), round1, "PUBLISHED")).isZero();
        assertThat(eventCount(f.roomId(), round2, "PUBLISHED")).isZero();
        assertThat(eventCount(f.roomId(), round2, "FAILED")).isZero();
        assertThat(jobs.claimNext()).isEmpty();
    }

    @Test
    void staleRound1ResultsIgnoredWhileRound2JobActiveThenOnlyRound2Publishes() {
        Fixture f = threePersonRoom();
        String round1 = f.roundId();
        String job1 = timeoutRound1(f, round1);
        String round2 = startRound2(f, round1);

        roundCommands.submitAnswer(new RoundCommand(f.b().id(), f.roomId(), round2), entries("清淡", ""));
        roundCommands.endCollection(new RoundCommand(f.owner().id(), f.roomId(), round2));
        assertThat(phase(round2)).isEqualTo("DECIDING");
        assertThat(collectionClosedAt(round2)).isNotNull();
        String job2 = activeJobId(round2);
        assertThat(job2).isNotBlank().isNotEqualTo(job1);
        DecisionInput claimed = jobs.claimNext().orElseThrow();
        assertThat(claimed.jobId()).isEqualTo(job2);
        assertThat(jobStatus(job2)).isEqualTo("RUNNING");
        assertThat(activeJobId(round2)).isEqualTo(job2);
        assertThat(answerCount(round2)).isEqualTo(1);
        int revisionBefore = revision(f.roomId());
        long seqBefore = lastEventSeq(f.roomId());
        int eventsBefore = eventCount(f.roomId());
        int round2EventsBefore = eventCount(f.roomId(), round2);

        jobs.complete(job1, proposal("旧结果"));
        jobs.fail(job1, new DecisionException(FailureEnum.UPSTREAM, true));

        assertThat(phase(round2)).isEqualTo("DECIDING");
        assertThat(activeJobId(round2)).isEqualTo(job2);
        assertThat(failure(round2)).isNull();
        assertThat(proposalJson(round2)).isNull();
        assertThat(jobStatus(job1)).isEqualTo("FAILED");
        assertThat(jobError(job1)).isEqualTo("TIMEOUT");
        assertThat(jobStatus(job2)).isEqualTo("RUNNING");
        assertThat(answerCount(round2)).isEqualTo(1);
        assertThat(answerCount(round1)).isZero();
        assertThat(revision(f.roomId())).isEqualTo(revisionBefore);
        assertThat(lastEventSeq(f.roomId())).isEqualTo(seqBefore);
        assertThat(eventCount(f.roomId())).isEqualTo(eventsBefore);
        assertThat(eventCount(f.roomId(), round2)).isEqualTo(round2EventsBefore);
        assertThat(eventCount(f.roomId(), round1, "PUBLISHED")).isZero();
        assertThat(eventCount(f.roomId(), round2, "PUBLISHED")).isZero();
        assertThat(eventCount(f.roomId(), round2, "FAILED")).isZero();
        assertThat(phase(round1)).isEqualTo("FAILED");
        assertThat(failure(round1)).isEqualTo("TIMEOUT");
        assertThat(proposalJson(round1)).isNull();

        jobs.complete(job2, proposal("新结果"));

        assertThat(phase(round2)).isEqualTo("PUBLISHED");
        assertThat(activeJobId(round2)).isNull();
        assertThat(proposalJson(round2)).contains("新结果").doesNotContain("旧结果");
        assertThat(jobStatus(job2)).isEqualTo("SUCCEEDED");
        assertThat(jobStatus(job1)).isEqualTo("FAILED");
        assertThat(jobError(job1)).isEqualTo("TIMEOUT");
        assertThat(eventCount(f.roomId(), round2, "PUBLISHED")).isEqualTo(1);
        assertThat(eventCount(f.roomId(), round1, "PUBLISHED")).isZero();
        assertThat(eventCount(f.roomId(), round2, "FAILED")).isZero();
        assertThat(answerCount(round2)).isZero();
        assertThat(answerCount(round1)).isZero();
        assertThat(revision(f.roomId())).isEqualTo(revisionBefore + 1);
        assertThat(lastEventSeq(f.roomId())).isEqualTo(seqBefore + 1);
        assertThat(phase(round1)).isEqualTo("FAILED");
        assertThat(failure(round1)).isEqualTo("TIMEOUT");
        assertThat(proposalJson(round1)).isNull();
        assertThat(jobs.claimNext()).isEmpty();
    }
}
