package com.howtosay.business;

import com.howtosay.business.common.error.BusinessException;
import com.howtosay.business.common.error.ErrorCodeEnum;
import com.howtosay.business.infrastructure.security.SessionTokens;
import com.howtosay.business.infrastructure.schedule.HistoryCleanup;
import com.howtosay.business.modules.decision.infrastructure.client.GrpcDecisionGateway;
import com.howtosay.business.modules.room.domain.repository.RoomRepository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import static org.mockito.Mockito.*;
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
import com.howtosay.business.modules.decision.infrastructure.client.DecisionProtoAdapter;
import com.howtosay.business.modules.round.app.query.RoundQueryService;
import com.howtosay.business.modules.round.dto.query.PreviousAnswerQuery;
import com.howtosay.business.modules.round.dto.req.StartDirectRequest;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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
    @Autowired RoundQueryService roundQueries;
    @Autowired DecisionJobService jobs;
    @Autowired SessionTokens tokens;
    @Autowired MockMvc mvc;
    @Autowired RoomRepository rooms;
    @Autowired PlatformTransactionManager transactions;
    @Autowired ThreadPoolTaskExecutor decisionExecutor;

    record TestUser(String id, String username) {}
    record Setup(TestUser owner, TestUser b, TestUser c, TestUser d, String roomId, String roundId, String jobId) {}

    @BeforeEach
    @AfterEach
    void cleanDatabase() {
        jdbc.execute("DELETE FROM agent_history_cleanup");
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
        assertThat(first.manualRetry()).isFalse();
        assertThat(second.manualRetry()).isTrue();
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
    void ownerCanContinueRetryVoteClearAndReuseTheLastQuestionnaire() throws Exception {
        Setup s = setup();
        var owner = new RoomCommand(s.owner().id(), s.roomId());
        var member = new RoomCommand(s.b().id(), s.roomId());
        DecisionInput first = jobs.claimNext().orElseThrow();
        assertThat(first.parentJobId()).isEmpty();
        assertThat(first.sessionId()).isNotBlank();
        jobs.complete(first.jobId(), proposal("一"));
        String base = "/api/v1/rooms/" + s.roomId();
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        String auth = "Bearer " + tokens.issue(owner.userId(), now, now.plusSeconds(3600));
        var body = """
                {"previous_round_id":"%s","expected_goal":"今晚去哪吃","prompt":"  提示  "}
                """.formatted(s.roundId());
        mvc.perform(post(base + "/rounds/direct").header("Authorization", auth)
                        .contentType("application/json").content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.current.phase").value("DECIDING"))
                .andExpect(jsonPath("$.current.config.type").value("DIRECT"))
                .andExpect(jsonPath("$.current.config.prompt").value("提示"))
                .andExpect(jsonPath("$.current.config.notice").value("公告"))
                .andExpect(jsonPath("$.current.config.sections").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.current.questionnaire_template.sections[0].title").value("想要的"))
                .andExpect(jsonPath("$.current.eligible").value(true))
                .andExpect(jsonPath("$.agent_session_id").doesNotHaveJsonPath());
        mvc.perform(post(base + "/rounds/direct").header("Authorization", auth)
                        .contentType("application/json").content(body))
                .andExpect(status().isConflict());
        assertBusiness(() -> roomCommands.clearAgentHistory(owner), ErrorCodeEnum.BAD_PHASE);
        String roundId = roomQueries.getRoom(new RoomQuery(owner.userId(), s.roomId())).shared().current().roundId();
        var round = new RoundCommand(owner.userId(), s.roomId(), roundId);
        DecisionInput second = jobs.claimNext().orElseThrow();
        var encoded = DecisionProtoAdapter.encode(second);
        assertThat(encoded.getInputType().name()).isEqualTo("DIRECT");
        assertThat(encoded.getSectionsCount() + encoded.getAnswersCount()).isZero();
        assertThat(encoded.getSessionId()).isEqualTo(first.sessionId());
        assertThat(encoded.getParentJobId()).isEqualTo(first.jobId());
        jobs.fail(second.jobId(), new DecisionException(FailureEnum.TIMEOUT, true));
        roundCommands.retryDecision(round);
        DecisionInput retry = jobs.claimNext().orElseThrow();
        assertThat(retry.asOf()).isEqualTo(second.asOf());
        assertThat(retry.parentJobId()).isEqualTo(first.jobId());
        jobs.complete(second.jobId(), proposal("丢弃"));
        jobs.complete(retry.jobId(), proposal("重试"));
        assertThat(jdbc.queryForList("SELECT kind FROM room_events WHERE round_id=? ORDER BY seq",
                String.class, roundId)).containsExactly("PROMPT", "DECIDING", "FAILED", "DECIDING", "PUBLISHED");
        roundCommands.startVote(round, 60);
        assertBusiness(() -> roomCommands.clearAgentHistory(owner), ErrorCodeEnum.BAD_PHASE);
        roundCommands.endVote(round);
        var next = RoundCommandAssembler.direct(owner.userId(), s.roomId(),
                new StartDirectRequest(roundId, "今晚去哪吃", "明天"));
        roundCommands.startRound(next);
        var third = jobs.claimNext().orElseThrow();
        assertThat(third.parentJobId()).isEqualTo(retry.jobId());
        jobs.complete(third.jobId(), proposal("三"));
        assertBusiness(() -> roomCommands.clearAgentHistory(member), ErrorCodeEnum.FORBIDDEN);
        var before = roomQueries.getRoom(new RoomQuery(owner.userId(), s.roomId())).shared();
        mvc.perform(delete(base + "/agent-history").header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.current.config.notice").value("公告"))
                .andExpect(jsonPath("$.current.proposal.title").value("三"))
                .andExpect(jsonPath("$.last_event_seq").value(before.lastEventSeq()));
        assertThat(jdbc.queryForList("SELECT session_id FROM agent_history_cleanup", String.class))
                .containsExactly(first.sessionId());
        var request = new StartRoundRequest(before.current().roundId(), "今晚去哪吃",
                new StartRoundRequest.Config("", "公告",
                        List.of(new StartRoundRequest.Section("new", "想要的")), 300));
        roundCommands.startRound(RoundCommandAssembler.start(owner.userId(), s.roomId(), request));
        var current = roomQueries.getRoom(new RoomQuery(owner.userId(), s.roomId())).shared().current();
        var previous = roundQueries.previousAnswer(new PreviousAnswerQuery(owner.userId(), s.roomId(), current.roundId()));
        assertThat(previous.sourceRoundId()).isEqualTo(s.roundId());
        assertThat(previous.entries().getFirst().text()).isEqualTo("清淡");
        assertThat(jdbc.queryForList("SELECT kind FROM room_events WHERE round_id=?",
                String.class, current.roundId())).containsExactly("COLLECTING");
        var reopened = new RoundCommand(owner.userId(), s.roomId(), current.roundId());
        roundCommands.submitAnswer(reopened, previous.entries());
        roundCommands.endCollection(reopened);
        DecisionInput fresh = jobs.claimNext().orElseThrow();
        assertThat(fresh.sessionId()).isNotEqualTo(first.sessionId());
        assertThat(fresh.parentJobId()).isEmpty();
        roomCommands.leaveRoom(owner);
        jobs.complete(fresh.jobId(), proposal("解散后"));
        assertThat(jdbc.queryForList("SELECT session_id FROM agent_history_cleanup", String.class))
                .containsExactlyInAnyOrder(first.sessionId(), fresh.sessionId());
    }

    @Test
    void firstDirectRequiresOwnerNonblankInputAndEligibleRoom() {
        var owner = user("owner");
        var member = user("member");
        var roomId = roomCommands.createRoom(owner.id(), "读书会");
        var request = new StartDirectRequest(null, "读书会", "讨论科幻");
        var direct = RoundCommandAssembler.direct(owner.id(), roomId, request);
        assertBusiness(() -> RoundCommandAssembler.direct(owner.id(), roomId,
                new StartDirectRequest(null, "读书会", "　 ")), ErrorCodeEnum.INVALID_INPUT);
        assertBusiness(() -> roundCommands.startRound(direct), ErrorCodeEnum.TOO_FEW_MEMBERS);
        for (TestUser user : List.of(member, user("other"))) {
            jdbc.update("INSERT INTO room_members(room_id,user_id,membership_epoch,joined_after_seq) VALUES(?,?,1,0)",
                    roomId, user.id());
        }
        assertBusiness(() -> roundCommands.startRound(RoundCommandAssembler.direct(member.id(), roomId, request)),
                ErrorCodeEnum.FORBIDDEN);
        roundCommands.startRound(direct);
        var job = jobs.claimNext().orElseThrow();
        assertThat(job.parentJobId()).isEmpty();
        jobs.fail(job.jobId(), new DecisionException(FailureEnum.TIMEOUT, true));
        roomCommands.clearAgentHistory(new RoomCommand(owner.id(), roomId));
        var current = roomQueries.getRoom(new RoomQuery(owner.id(), roomId)).shared().current();
        assertThat(current.notice()).isEmpty();
        assertThat(current.template()).isNull();
        assertThat(current.canRetry()).isFalse();
        assertBusiness(() -> roundCommands.retryDecision(new RoundCommand(owner.id(), roomId, current.roundId())),
                ErrorCodeEnum.BAD_PHASE);
    }

    @Test
    void rollbackAndCleanupRecoveryNeverAdvanceOrDeleteTheNewSession() {
        Setup s = setup();
        var owner = new RoomCommand(s.owner().id(), s.roomId());
        var first = jobs.claimNext().orElseThrow();
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            jobs.complete(first.jobId(), proposal("回滚"));
            assertThat(rooms.findById(s.roomId()).orElseThrow().agentHeadJobId()).isEqualTo(first.jobId());
            tx.setRollbackOnly();
        });
        assertThat(rooms.findById(s.roomId()).orElseThrow().agentHeadJobId()).isNull();
        jobs.complete(first.jobId(), proposal("成功"));
        roomCommands.clearAgentHistory(owner);
        String current = rooms.findById(s.roomId()).orElseThrow().agentSessionId();
        var gateway = mock(GrpcDecisionGateway.class);
        doThrow(io.grpc.Status.UNAVAILABLE.asRuntimeException()).doNothing()
                .when(gateway).clearHistory(first.sessionId());
        new HistoryCleanup(rooms, gateway, decisionExecutor).runOnce();
        assertThat(rooms.pendingCleanup()).containsExactly(first.sessionId());
        new HistoryCleanup(rooms, gateway, decisionExecutor).runOnce();
        assertThat(rooms.pendingCleanup()).isEmpty();
        verify(gateway, times(2)).clearHistory(first.sessionId());
        verify(gateway, never()).clearHistory(current);
        assertThat(rooms.findById(s.roomId()).orElseThrow().agentSessionId()).isEqualTo(current);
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
