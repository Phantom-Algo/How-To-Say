package com.howtosay.business;

import com.howtosay.business.common.error.BusinessException;
import com.howtosay.business.common.error.ErrorCodeEnum;
import com.howtosay.business.modules.decision.app.cmd.DecisionJobService;
import com.howtosay.business.modules.decision.domain.value.DecisionInput;
import com.howtosay.business.modules.decision.domain.value.Proposal;
import com.howtosay.business.modules.decision.enums.FailureEnum;
import com.howtosay.business.modules.decision.enums.ModeEnum;
import com.howtosay.business.modules.decision.error.DecisionException;
import com.howtosay.business.modules.room.app.cmd.RoomCommandService;
import com.howtosay.business.modules.room.dto.cmd.RoomCommand;
import com.howtosay.business.modules.room.enums.DepartureEnum;
import com.howtosay.business.modules.round.app.cmd.RoundCommandService;
import com.howtosay.business.modules.round.assembler.RoundCommandAssembler;
import com.howtosay.business.modules.round.domain.value.Questionnaire;
import com.howtosay.business.modules.round.dto.cmd.RoundCommand;
import com.howtosay.business.modules.round.dto.req.StartRoundRequest;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/hts_business_test?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true",
        "spring.flyway.enabled=true",
        "agent.mode=stub",
        "JWT_SECRET=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "ANSWER_REUSE_KEY=BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=",
        "hts.decision.scheduler.enabled=false"
})
class D9EdgeIntegrationTest {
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
        String roundId = jdbc.queryForObject("SELECT current_round_id FROM rooms WHERE room_id = ?",
                String.class, roomId);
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

    private void assertBusiness(Runnable action, ErrorCodeEnum code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.code()).isEqualTo(code));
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

    private Integer eventCount(String roomId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM room_events WHERE room_id = ?", Integer.class, roomId);
    }

    private Integer answerCount(String roundId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM answers WHERE round_id = ?", Integer.class, roundId);
    }

    @Test
    void zeroSubmissionExpiredSubmitClosesAsEmptyAndRejectsLate() {
        Fixture f = threePersonRoom();
        int revisionBefore = revision(f.roomId());
        long seqBefore = lastEventSeq(f.roomId());
        jdbc.update("UPDATE rounds SET deadline_at = UTC_TIMESTAMP(6) WHERE id = ?", f.roundId());

        assertBusiness(() -> roundCommands.submitAnswer(
                new RoundCommand(f.b().id(), f.roomId(), f.roundId()), entries("迟到", "")),
                ErrorCodeEnum.DEADLINE_PASSED);

        assertThat(phase(f.roundId())).isEqualTo("EMPTY");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM decision_jobs WHERE round_id = ?",
                Integer.class, f.roundId())).isZero();
        assertThat(answerCount(f.roundId())).isZero();
        assertThat(jdbc.queryForObject("SELECT collection_closed_at FROM rounds WHERE id = ?",
                Object.class, f.roundId())).isNull();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM round_members WHERE round_id = ? AND submitted = TRUE
                """, Integer.class, f.roundId())).isZero();
        assertThat(jdbc.queryForList("SELECT kind FROM room_events WHERE room_id = ? AND round_id = ? ORDER BY seq",
                String.class, f.roomId(), f.roundId())).containsExactly("COLLECTING", "EMPTY");
        assertThat(revision(f.roomId())).isEqualTo(revisionBefore + 1);
        assertThat(lastEventSeq(f.roomId())).isEqualTo(seqBefore + 1);
    }

    @Test
    void concurrentEndCollectionAndCloseIfDueAdvanceExactlyOnce() throws Exception {
        Fixture f = threePersonRoom();
        roundCommands.submitAnswer(
                new RoundCommand(f.b().id(), f.roomId(), f.roundId()), entries("清淡", ""));
        jdbc.update("UPDATE rounds SET deadline_at = UTC_TIMESTAMP(6) WHERE id = ?", f.roundId());
        int revisionBefore = revision(f.roomId());
        long seqBefore = lastEventSeq(f.roomId());

        CyclicBarrier barrier = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        Object endOutcome;
        Throwable dueFailure;
        try {
            Future<Object> endFuture = pool.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                try {
                    roundCommands.endCollection(new RoundCommand(f.owner().id(), f.roomId(), f.roundId()));
                    return "OK";
                } catch (BusinessException error) {
                    return error.code();
                }
            });
            Future<Throwable> dueFuture = pool.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                try {
                    roundCommands.closeIfDue(f.roomId(), f.roundId());
                    return null;
                } catch (Throwable error) {
                    return error;
                }
            });
            endOutcome = endFuture.get(30, TimeUnit.SECONDS);
            dueFailure = dueFuture.get(30, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        assertThat(dueFailure).isNull();
        assertThat(endOutcome).isIn("OK", ErrorCodeEnum.BAD_PHASE);
        assertThat(phase(f.roundId())).isEqualTo("DECIDING");
        String jobId = activeJobId(f.roundId());
        assertThat(jobId).isNotBlank();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM decision_jobs WHERE job_id = ? AND round_id = ? AND attempt = 1 AND status = 'PENDING'
                """, Integer.class, jobId, f.roundId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM decision_jobs WHERE round_id = ?",
                Integer.class, f.roundId())).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT kind FROM room_events WHERE room_id = ? AND round_id = ? ORDER BY seq",
                String.class, f.roomId(), f.roundId())).containsExactly("COLLECTING", "DECIDING");
        assertThat(revision(f.roomId())).isEqualTo(revisionBefore + 1);
        assertThat(lastEventSeq(f.roomId())).isEqualTo(seqBefore + 1);
        assertThat(answerCount(f.roundId())).isEqualTo(1);
    }

    @Test
    void dissolvedRoomIgnoresLateDecisionCompleteAndFail() {
        Fixture f = threePersonRoom();
        roundCommands.submitAnswer(
                new RoundCommand(f.b().id(), f.roomId(), f.roundId()), entries("清淡", ""));
        roundCommands.endCollection(new RoundCommand(f.owner().id(), f.roomId(), f.roundId()));
        String jobId = activeJobId(f.roundId());
        assertThat(jobId).isNotBlank();

        assertThat(roomCommands.leaveRoom(new RoomCommand(f.owner().id(), f.roomId())))
                .isEqualTo(DepartureEnum.DISSOLVED);
        assertThat(jdbc.queryForObject("SELECT dissolved_at FROM rooms WHERE room_id = ?",
                Object.class, f.roomId())).isNotNull();
        assertThat(activeJobId(f.roundId())).isNull();
        assertThat(jdbc.queryForObject("SELECT status FROM decision_jobs WHERE job_id = ?",
                String.class, jobId)).isEqualTo("CANCELLED");
        assertThat(answerCount(f.roundId())).isZero();

        int revisionBefore = revision(f.roomId());
        long seqBefore = lastEventSeq(f.roomId());
        int eventsBefore = eventCount(f.roomId());

        jobs.complete(jobId, proposal("解散后迟到"));
        jobs.fail(jobId, new DecisionException(FailureEnum.UPSTREAM, true));

        assertThat(phase(f.roundId())).isEqualTo("DECIDING");
        assertThat(activeJobId(f.roundId())).isNull();
        assertThat(jdbc.queryForObject("SELECT proposal_json FROM rounds WHERE id = ?",
                String.class, f.roundId())).isNull();
        assertThat(jdbc.queryForObject("SELECT status FROM decision_jobs WHERE job_id = ?",
                String.class, jobId)).isEqualTo("CANCELLED");
        assertThat(revision(f.roomId())).isEqualTo(revisionBefore);
        assertThat(lastEventSeq(f.roomId())).isEqualTo(seqBefore);
        assertThat(eventCount(f.roomId())).isEqualTo(eventsBefore);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM room_events WHERE room_id = ? AND round_id = ?
                AND kind IN ('PUBLISHED', 'FAILED')
                """, Integer.class, f.roomId(), f.roundId())).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM answers WHERE round_id = ?",
                Integer.class, f.roundId())).isZero();
    }

    @Test
    void staleAttemptOneResultsAfterRetryDoNotOverwrite() {
        Fixture f = threePersonRoom();
        roundCommands.submitAnswer(
                new RoundCommand(f.b().id(), f.roomId(), f.roundId()), entries("清淡", ""));
        roundCommands.endCollection(new RoundCommand(f.owner().id(), f.roomId(), f.roundId()));
        String job1 = activeJobId(f.roundId());
        assertThat(job1).isNotBlank();

        DecisionInput first = jobs.claimNext().orElseThrow();
        assertThat(first.jobId()).isEqualTo(job1);
        jobs.fail(job1, new DecisionException(FailureEnum.TIMEOUT, true));
        assertThat(phase(f.roundId())).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("SELECT can_retry FROM rounds WHERE id = ?",
                Boolean.class, f.roundId())).isTrue();

        roundCommands.retryDecision(new RoundCommand(f.owner().id(), f.roomId(), f.roundId()));
        String job2 = activeJobId(f.roundId());
        assertThat(job2).isNotBlank().isNotEqualTo(job1);
        DecisionInput second = jobs.claimNext().orElseThrow();
        assertThat(second.jobId()).isEqualTo(job2);
        assertThat(jdbc.queryForObject("SELECT status FROM decision_jobs WHERE job_id = ?",
                String.class, job1)).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("SELECT status FROM decision_jobs WHERE job_id = ?",
                String.class, job2)).isEqualTo("RUNNING");

        int revisionBefore = revision(f.roomId());
        long seqBefore = lastEventSeq(f.roomId());
        int eventsBefore = eventCount(f.roomId());
        int answersBefore = answerCount(f.roundId());

        jobs.complete(job1, proposal("迟到结果"));
        jobs.fail(job1, new DecisionException(FailureEnum.UPSTREAM, true));

        assertThat(phase(f.roundId())).isEqualTo("DECIDING");
        assertThat(activeJobId(f.roundId())).isEqualTo(job2);
        assertThat(jdbc.queryForObject("SELECT proposal_json FROM rounds WHERE id = ?",
                String.class, f.roundId())).isNull();
        assertThat(revision(f.roomId())).isEqualTo(revisionBefore);
        assertThat(lastEventSeq(f.roomId())).isEqualTo(seqBefore);
        assertThat(eventCount(f.roomId())).isEqualTo(eventsBefore);
        assertThat(answerCount(f.roundId())).isEqualTo(answersBefore);
        assertThat(jdbc.queryForObject("SELECT status FROM decision_jobs WHERE job_id = ?",
                String.class, job1)).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("SELECT error_code FROM decision_jobs WHERE job_id = ?",
                String.class, job1)).isEqualTo("TIMEOUT");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM room_events WHERE room_id = ? AND round_id = ? AND kind = 'DECIDING'
                """, Integer.class, f.roomId(), f.roundId())).isEqualTo(2);

        jobs.complete(job2, proposal("正常结果"));

        assertThat(phase(f.roundId())).isEqualTo("PUBLISHED");
        assertThat(activeJobId(f.roundId())).isNull();
        assertThat(jdbc.queryForObject("SELECT proposal_json FROM rounds WHERE id = ?",
                String.class, f.roundId())).contains("正常结果");
        assertThat(jdbc.queryForObject("SELECT status FROM decision_jobs WHERE job_id = ?",
                String.class, job1)).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("SELECT status FROM decision_jobs WHERE job_id = ?",
                String.class, job2)).isEqualTo("SUCCEEDED");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM room_events WHERE room_id = ? AND round_id = ? AND kind = 'PUBLISHED'
                """, Integer.class, f.roomId(), f.roundId())).isEqualTo(1);
        assertThat(answerCount(f.roundId())).isZero();
        assertThat(revision(f.roomId())).isEqualTo(revisionBefore + 1);
        assertThat(eventCount(f.roomId())).isEqualTo(eventsBefore + 1);
    }
}
