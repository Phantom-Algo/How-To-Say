package com.howtosay.business;

import com.howtosay.business.common.error.BusinessException;
import com.howtosay.business.common.error.ErrorCodeEnum;
import com.howtosay.business.infrastructure.security.SessionTokens;
import com.howtosay.business.modules.decision.app.cmd.DecisionJobService;
import com.howtosay.business.modules.decision.domain.value.DecisionInput;
import com.howtosay.business.modules.decision.domain.value.Proposal;
import com.howtosay.business.modules.decision.enums.FailureEnum;
import com.howtosay.business.modules.decision.enums.ModeEnum;
import com.howtosay.business.modules.decision.error.DecisionException;
import com.howtosay.business.modules.room.app.cmd.RoomCommandService;
import com.howtosay.business.modules.room.app.query.RoomQueryService;
import com.howtosay.business.modules.room.dto.cmd.RoomCommand;
import com.howtosay.business.modules.room.dto.query.RoomQuery;
import com.howtosay.business.modules.round.app.cmd.RoundCommandService;
import com.howtosay.business.modules.round.assembler.RoundCommandAssembler;
import com.howtosay.business.modules.round.dto.cmd.RoundCommand;
import com.howtosay.business.modules.round.dto.req.StartRoundRequest;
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
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/hts_business_test?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true",
        "spring.flyway.enabled=true",
        "agent.mode=stub",
        "JWT_SECRET=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "ANSWER_REUSE_KEY=BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=",
        "hts.decision.scheduler.enabled=false"
})
@AutoConfigureMockMvc
class DecisionJobIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired RoomCommandService roomCommands;
    @Autowired RoomQueryService roomQueries;
    @Autowired RoundCommandService roundCommands;
    @Autowired DecisionJobService jobs;
    @Autowired SessionTokens tokens;
    @Autowired MockMvc mvc;

    record TestUser(String id, String username) {}
    record Setup(TestUser owner, TestUser b, TestUser c, TestUser d, String roomId, String roundId, String jobId) {}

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

    private Setup setup() {
        TestUser owner = user("owner");
        TestUser b = user("memberb");
        TestUser c = user("memberc");
        TestUser d = user("memberd");
        String roomId = roomCommands.createRoom(owner.id(), "今晚去哪吃");
        for (TestUser member : List.of(b, c, d)) {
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
        roundCommands.submitAnswer(new RoundCommand(owner.id(), roomId, roundId),
                List.of(new com.howtosay.business.modules.round.domain.value.Questionnaire.Entry("want", "清淡"),
                        new com.howtosay.business.modules.round.domain.value.Questionnaire.Entry("avoid", "")));
        roundCommands.submitAnswer(new RoundCommand(b.id(), roomId, roundId),
                List.of(new com.howtosay.business.modules.round.domain.value.Questionnaire.Entry("want", ""),
                        new com.howtosay.business.modules.round.domain.value.Questionnaire.Entry("avoid", "辣")));
        roundCommands.endCollection(new RoundCommand(owner.id(), roomId, roundId));
        String jobId = jdbc.queryForObject("SELECT active_job_id FROM rounds WHERE id = ?", String.class, roundId);
        assertThat(jobId).isNotBlank();
        return new Setup(owner, b, c, d, roomId, roundId, jobId);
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

    @Test
    void claimCompletePublishesAndCleansAnswers() {
        Setup s = setup();
        roomCommands.updateGoal(new RoomCommand(s.owner().id(), s.roomId()), "后来修改的目标");

        DecisionInput input = jobs.claimNext().orElseThrow();
        assertThat(input.jobId()).isEqualTo(s.jobId());
        assertThat(input.goal()).isEqualTo("今晚去哪吃");
        assertThat(input.prompt()).isEqualTo("提示");
        assertThat(input.answers()).hasSize(2);
        assertThat(input.questionnaire().sections()).extracting("title").containsExactly("想要的", "不想要的");
        LocalDateTime closedAt = jdbc.queryForObject("SELECT collection_closed_at FROM rounds WHERE id = ?",
                LocalDateTime.class, s.roundId());
        assertThat(input.asOf()).isEqualTo(closedAt.toInstant(ZoneOffset.UTC));
        assertThat(jdbc.queryForObject("SELECT status FROM decision_jobs WHERE job_id = ?", String.class, s.jobId()))
                .isEqualTo("RUNNING");
        assertThat(jdbc.queryForObject("SELECT lease_until FROM decision_jobs WHERE job_id = ?",
                Object.class, s.jobId())).isNotNull();
        assertThat(jobs.claimNext()).isEmpty();

        int revisionBefore = jdbc.queryForObject("SELECT revision FROM rooms WHERE room_id = ?", Integer.class, s.roomId());
        jobs.complete(s.jobId(), proposal("去食堂"));

        assertThat(jdbc.queryForObject("SELECT status FROM decision_jobs WHERE job_id = ?", String.class, s.jobId()))
                .isEqualTo("SUCCEEDED");
        assertThat(jdbc.queryForObject("SELECT phase FROM rounds WHERE id = ?", String.class, s.roundId()))
                .isEqualTo("PUBLISHED");
        assertThat(jdbc.queryForObject("SELECT active_job_id FROM rounds WHERE id = ?", String.class, s.roundId()))
                .isNull();
        assertThat(jdbc.queryForObject("SELECT proposal_json FROM rounds WHERE id = ?", String.class, s.roundId()))
                .contains("去食堂");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM answers WHERE round_id = ?", Integer.class, s.roundId()))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM answer_reuse WHERE room_id = ?", Integer.class, s.roomId()))
                .isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM room_events WHERE room_id = ? AND round_id = ? "
                + "AND kind = 'PUBLISHED' AND proposal_json IS NOT NULL", Integer.class, s.roomId(), s.roundId()))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT revision FROM rooms WHERE room_id = ?", Integer.class, s.roomId()))
                .isEqualTo(revisionBefore + 1);
        var view = roomQueries.getRoom(new RoomQuery(s.owner().id(), s.roomId()));
        assertThat(view.shared().current().phase().name()).isEqualTo("PUBLISHED");
        assertThat(view.shared().current().proposal().title()).isEqualTo("去食堂");

        int eventsBefore = jdbc.queryForObject("SELECT COUNT(*) FROM room_events WHERE room_id = ?", Integer.class, s.roomId());
        jobs.complete(s.jobId(), proposal("迟到覆盖"));
        jobs.fail(s.jobId(), new DecisionException(FailureEnum.UPSTREAM, true));
        assertThat(jdbc.queryForObject("SELECT proposal_json FROM rounds WHERE id = ?", String.class, s.roundId()))
                .contains("去食堂");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM room_events WHERE room_id = ?", Integer.class, s.roomId()))
                .isEqualTo(eventsBefore);
        assertThat(jdbc.queryForObject("SELECT revision FROM rooms WHERE room_id = ?", Integer.class, s.roomId()))
                .isEqualTo(revisionBefore + 1);
    }

    @Test
    void failRetryableThenRetryAttempt2AndTerminalCleanup() {
        Setup s = setup();
        DecisionInput first = jobs.claimNext().orElseThrow();
        LocalDateTime closedAt = jdbc.queryForObject("SELECT collection_closed_at FROM rounds WHERE id = ?",
                LocalDateTime.class, s.roundId());

        jobs.fail(s.jobId(), new DecisionException(FailureEnum.TIMEOUT, true));
        assertThat(jdbc.queryForObject("SELECT phase FROM rounds WHERE id = ?", String.class, s.roundId()))
                .isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("SELECT failure FROM rounds WHERE id = ?", String.class, s.roundId()))
                .isEqualTo("TIMEOUT");
        assertThat(jdbc.queryForObject("SELECT can_retry FROM rounds WHERE id = ?", Boolean.class, s.roundId())).isTrue();
        assertThat(jdbc.queryForObject("SELECT active_job_id FROM rounds WHERE id = ?", String.class, s.roundId()))
                .isNull();
        assertThat(jdbc.queryForObject("SELECT error_code FROM decision_jobs WHERE job_id = ?",
                String.class, s.jobId())).isEqualTo("TIMEOUT");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM answers WHERE round_id = ?", Integer.class, s.roundId()))
                .isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT text FROM room_events WHERE room_id = ? AND round_id = ? "
                + "AND kind = 'FAILED'", String.class, s.roomId(), s.roundId())).isEqualTo("生成失败，请稍后重试");
        assertThat(jobs.claimNext()).isEmpty();

        assertBusiness(() -> roundCommands.retryDecision(new RoundCommand(s.b().id(), s.roomId(), s.roundId())),
                ErrorCodeEnum.FORBIDDEN);
        roundCommands.retryDecision(new RoundCommand(s.owner().id(), s.roomId(), s.roundId()));
        assertThat(jdbc.queryForObject("SELECT phase FROM rounds WHERE id = ?", String.class, s.roundId()))
                .isEqualTo("DECIDING");
        assertThat(jdbc.queryForObject("SELECT active_job_id FROM rounds WHERE id = ?", String.class, s.roundId()))
                .isNotEqualTo(s.jobId());
        assertThat(jdbc.queryForObject("SELECT attempt FROM decision_jobs WHERE round_id = ? AND status = 'PENDING'",
                Integer.class, s.roundId())).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT collection_closed_at FROM rounds WHERE id = ?",
                LocalDateTime.class, s.roundId())).isEqualTo(closedAt);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM answers WHERE round_id = ?", Integer.class, s.roundId()))
                .isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM room_events WHERE room_id = ? AND round_id = ? "
                + "AND kind = 'DECIDING'", Integer.class, s.roomId(), s.roundId())).isEqualTo(2);

        DecisionInput second = jobs.claimNext().orElseThrow();
        assertThat(second.jobId()).isNotEqualTo(first.jobId());
        assertThat(second.asOf()).isEqualTo(closedAt.toInstant(ZoneOffset.UTC));
        jobs.fail(second.jobId(), new DecisionException(FailureEnum.TIMEOUT, true));
        assertThat(jdbc.queryForObject("SELECT failure FROM rounds WHERE id = ?", String.class, s.roundId()))
                .isEqualTo("TIMEOUT");
        assertThat(jdbc.queryForObject("SELECT can_retry FROM rounds WHERE id = ?", Boolean.class, s.roundId())).isFalse();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM answers WHERE round_id = ?", Integer.class, s.roundId()))
                .isZero();
        assertBusiness(() -> roundCommands.retryDecision(new RoundCommand(s.owner().id(), s.roomId(), s.roundId())),
                ErrorCodeEnum.BAD_PHASE);
    }

    @Test
    void nonRetryableFailureCleansAnswersAndNewRoundCleansPreviousAnswers() {
        Setup s = setup();
        jobs.claimNext().orElseThrow();
        jobs.fail(s.jobId(), new DecisionException(FailureEnum.UPSTREAM, false));
        assertThat(jdbc.queryForObject("SELECT can_retry FROM rounds WHERE id = ?", Boolean.class, s.roundId())).isFalse();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM answers WHERE round_id = ?", Integer.class, s.roundId()))
                .isZero();
        assertBusiness(() -> roundCommands.retryDecision(new RoundCommand(s.owner().id(), s.roomId(), s.roundId())),
                ErrorCodeEnum.BAD_PHASE);

        Setup s2 = setup();
        jobs.claimNext().orElseThrow();
        jobs.fail(s2.jobId(), new DecisionException(FailureEnum.TIMEOUT, true));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM answers WHERE round_id = ?", Integer.class, s2.roundId()))
                .isEqualTo(2);
        var next = new StartRoundRequest(s2.roundId(), "今晚去哪吃",
                new StartRoundRequest.Config("提示", "公告",
                        List.of(new StartRoundRequest.Section("want", "想要的"),
                                new StartRoundRequest.Section("avoid", "不想要的")), 300));
        roundCommands.startRound(RoundCommandAssembler.start(s2.owner().id(), s2.roomId(), next));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM answers WHERE round_id = ?", Integer.class, s2.roundId()))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM answer_reuse WHERE room_id = ?", Integer.class, s2.roomId()))
                .isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT current_round_id FROM rooms WHERE room_id = ?",
                String.class, s2.roomId())).isNotEqualTo(s2.roundId());
    }

    @Test
    void leaseExpiryMarksTimeoutAndIgnoresLateResults() {
        Setup s = setup();
        jobs.claimNext().orElseThrow();
        jdbc.update("UPDATE decision_jobs SET lease_until = UTC_TIMESTAMP(6) - INTERVAL 1 SECOND WHERE job_id = ?",
                s.jobId());
        jobs.expireLeases();

        assertThat(jdbc.queryForObject("SELECT status FROM decision_jobs WHERE job_id = ?", String.class, s.jobId()))
                .isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("SELECT error_code FROM decision_jobs WHERE job_id = ?",
                String.class, s.jobId())).isEqualTo("TIMEOUT");
        assertThat(jdbc.queryForObject("SELECT phase FROM rounds WHERE id = ?", String.class, s.roundId()))
                .isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("SELECT failure FROM rounds WHERE id = ?", String.class, s.roundId()))
                .isEqualTo("TIMEOUT");
        assertThat(jdbc.queryForObject("SELECT can_retry FROM rounds WHERE id = ?", Boolean.class, s.roundId())).isTrue();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM answers WHERE round_id = ?", Integer.class, s.roundId()))
                .isEqualTo(2);
        int events = jdbc.queryForObject("SELECT COUNT(*) FROM room_events WHERE room_id = ?", Integer.class, s.roomId());
        int revision = jdbc.queryForObject("SELECT revision FROM rooms WHERE room_id = ?", Integer.class, s.roomId());
        jobs.complete(s.jobId(), proposal("迟到"));
        jobs.fail(s.jobId(), new DecisionException(FailureEnum.UPSTREAM, true));
        assertThat(jdbc.queryForObject("SELECT phase FROM rounds WHERE id = ?", String.class, s.roundId()))
                .isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM room_events WHERE room_id = ?", Integer.class, s.roomId()))
                .isEqualTo(events);
        assertThat(jdbc.queryForObject("SELECT revision FROM rooms WHERE room_id = ?", Integer.class, s.roomId()))
                .isEqualTo(revision);

        roundCommands.retryDecision(new RoundCommand(s.owner().id(), s.roomId(), s.roundId()));
        DecisionInput second = jobs.claimNext().orElseThrow();
        jdbc.update("UPDATE decision_jobs SET lease_until = UTC_TIMESTAMP(6) - INTERVAL 1 SECOND WHERE job_id = ?",
                second.jobId());
        jobs.expireLeases();
        assertThat(jdbc.queryForObject("SELECT can_retry FROM rounds WHERE id = ?", Boolean.class, s.roundId())).isFalse();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM answers WHERE round_id = ?", Integer.class, s.roundId()))
                .isZero();
        jobs.expireLeases();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM room_events WHERE room_id = ? AND round_id = ? "
                + "AND kind = 'FAILED'", Integer.class, s.roomId(), s.roundId())).isEqualTo(2);
    }

    @Test
    void claimWithInvalidAnswerSetFailsNonRetryable() {
        Setup s = setup();
        jdbc.update("DELETE FROM answers WHERE round_id = ?", s.roundId());
        assertThat(jobs.claimNext()).isEmpty();
        assertThat(jdbc.queryForObject("SELECT phase FROM rounds WHERE id = ?", String.class, s.roundId()))
                .isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("SELECT failure FROM rounds WHERE id = ?", String.class, s.roundId()))
                .isEqualTo("INVALID_RESULT");
        assertThat(jdbc.queryForObject("SELECT can_retry FROM rounds WHERE id = ?", Boolean.class, s.roundId())).isFalse();
        assertThat(jdbc.queryForObject("SELECT status FROM decision_jobs WHERE job_id = ?", String.class, s.jobId()))
                .isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("SELECT error_code FROM decision_jobs WHERE job_id = ?",
                String.class, s.jobId())).isEqualTo("INVALID_RESULT");
    }

    @Test
    void httpRetryRouteAndRoundApiContract() throws Exception {
        Setup s = setup();
        jobs.claimNext().orElseThrow();
        jobs.fail(s.jobId(), new DecisionException(FailureEnum.TIMEOUT, true));
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        String ownerToken = tokens.issue(s.owner().id(), now, now.plus(1, ChronoUnit.HOURS));
        String memberToken = tokens.issue(s.b().id(), now, now.plus(1, ChronoUnit.HOURS));

        mvc.perform(post("/api/v1/rooms/" + s.roomId() + "/rounds/" + s.roundId() + "/retry")
                        .header("Authorization", "Bearer " + memberToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(post("/api/v1/rooms/" + s.roomId() + "/rounds/" + s.roundId() + "/retry")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.current.phase").value("DECIDING"))
                .andExpect(jsonPath("$.current.failure").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.current.can_retry").value(false));
        mvc.perform(post("/api/v1/rooms/" + s.roomId() + "/rounds/" + s.roundId() + "/retry")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BAD_PHASE"));
    }
}
