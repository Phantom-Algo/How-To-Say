package com.howtosay.business;

import com.howtosay.agent.v1.DecisionRequest;
import com.howtosay.agent.v1.DecisionServiceGrpc.DecisionServiceBlockingStub;
import com.howtosay.business.modules.decision.app.cmd.DecisionJobService;
import com.howtosay.business.modules.decision.domain.service.DecisionGateway;
import com.howtosay.business.modules.decision.domain.value.DecisionInput;
import com.howtosay.business.modules.decision.enums.FailureEnum;
import com.howtosay.business.modules.decision.error.DecisionException;
import com.howtosay.business.modules.decision.infrastructure.client.DecisionWorker;
import com.howtosay.business.modules.decision.infrastructure.client.GrpcDecisionGateway;
import com.howtosay.business.modules.room.app.cmd.RoomCommandService;
import com.howtosay.business.modules.round.app.cmd.RoundCommandService;
import com.howtosay.business.modules.round.assembler.RoundCommandAssembler;
import com.howtosay.business.modules.round.domain.value.Questionnaire;
import com.howtosay.business.modules.round.dto.cmd.RoundCommand;
import com.howtosay.business.modules.round.dto.req.StartRoundRequest;
import io.grpc.Status;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/hts_business_test?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true",
        "spring.flyway.enabled=true",
        "agent.mode=stub",
        "JWT_SECRET=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "ANSWER_REUSE_KEY=BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=",
        "hts.decision.scheduler.enabled=false"
})
class D10GrpcErrorMappingIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired RoomCommandService roomCommands;
    @Autowired RoundCommandService roundCommands;
    @Autowired DecisionJobService jobs;
    @Autowired DecisionWorker worker;
    @MockitoBean DecisionGateway gateway;

    record TestUser(String id, String username) {}
    record Setup(TestUser owner, TestUser b, TestUser c, String roomId, String roundId, String jobId) {}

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
        roundCommands.submitAnswer(new RoundCommand(b.id(), roomId, roundId),
                List.of(new Questionnaire.Entry("want", "清淡"), new Questionnaire.Entry("avoid", "")));
        roundCommands.endCollection(new RoundCommand(owner.id(), roomId, roundId));
        String jobId = activeJobId(roundId);
        assertThat(jobId).isNotBlank();
        return new Setup(owner, b, c, roomId, roundId, jobId);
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

    private String jobStatus(String jobId) {
        return jdbc.queryForObject("SELECT status FROM decision_jobs WHERE job_id = ?", String.class, jobId);
    }

    private String jobError(String jobId) {
        return jdbc.queryForObject("SELECT error_code FROM decision_jobs WHERE job_id = ?", String.class, jobId);
    }

    private Integer answerCount(String roundId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM answers WHERE round_id = ?", Integer.class, roundId);
    }

    private Integer revision(String roomId) {
        return jdbc.queryForObject("SELECT revision FROM rooms WHERE room_id = ?", Integer.class, roomId);
    }

    private Integer eventCount(String roomId, String roundId, String kind) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM room_events WHERE room_id = ? AND round_id = ? AND kind = ?
                """, Integer.class, roomId, roundId, kind);
    }

    @Test
    void mapErrorCoversAllStatusCodesAndRetryBudget() {
        DecisionException deadline = GrpcDecisionGateway.mapError(Status.Code.DEADLINE_EXCEEDED);
        assertThat(deadline.failure()).isEqualTo(FailureEnum.TIMEOUT);
        assertThat(deadline.canRetry(1)).isTrue();
        assertThat(deadline.canRetry(2)).isFalse();
        assertThat(deadline.getMessage()).isEqualTo("TIMEOUT");

        DecisionException dataLoss = GrpcDecisionGateway.mapError(Status.Code.DATA_LOSS);
        assertThat(dataLoss.failure()).isEqualTo(FailureEnum.INVALID_RESULT);
        assertThat(dataLoss.canRetry(1)).isTrue();
        assertThat(dataLoss.canRetry(2)).isFalse();
        assertThat(dataLoss.getMessage()).isEqualTo("INVALID_RESULT");

        Set<Status.Code> nonRetryable = EnumSet.of(
                Status.Code.INVALID_ARGUMENT,
                Status.Code.UNAUTHENTICATED,
                Status.Code.PERMISSION_DENIED,
                Status.Code.UNIMPLEMENTED);
        for (Status.Code code : Status.Code.values()) {
            if (code == Status.Code.DEADLINE_EXCEEDED || code == Status.Code.DATA_LOSS) continue;
            DecisionException error = GrpcDecisionGateway.mapError(code);
            assertThat(error.failure()).as("failure of %s", code).isEqualTo(FailureEnum.UPSTREAM);
            assertThat(error.getMessage()).as("message of %s", code).isEqualTo("UPSTREAM");
            assertThat(error.canRetry(1)).as("canRetry(1) of %s", code)
                    .isEqualTo(!nonRetryable.contains(code));
            assertThat(error.canRetry(2)).as("canRetry(2) of %s", code).isFalse();
        }
    }

    @Test
    void workerMapsTimeoutThroughControlledGatewayAndRetryBudget() {
        Setup s = setup();
        doThrow(new DecisionException(FailureEnum.TIMEOUT, true)).when(gateway).decide(any());

        worker.runOnce();

        assertThat(jobStatus(s.jobId())).isEqualTo("FAILED");
        assertThat(jobError(s.jobId())).isEqualTo("TIMEOUT");
        assertThat(phase(s.roundId())).isEqualTo("FAILED");
        assertThat(failure(s.roundId())).isEqualTo("TIMEOUT");
        assertThat(canRetry(s.roundId())).isTrue();
        assertThat(activeJobId(s.roundId())).isNull();
        assertThat(proposalJson(s.roundId())).isNull();
        assertThat(answerCount(s.roundId())).isEqualTo(1);
        assertThat(eventCount(s.roomId(), s.roundId(), "FAILED")).isEqualTo(1);
        assertThat(eventCount(s.roomId(), s.roundId(), "PUBLISHED")).isZero();
        assertThat(eventCount(s.roomId(), s.roundId(), "DECIDING")).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT text FROM room_events WHERE room_id = ? AND round_id = ? AND kind = 'FAILED'
                """, String.class, s.roomId(), s.roundId())).isEqualTo("生成失败，请稍后重试");

        roundCommands.retryDecision(new RoundCommand(s.owner().id(), s.roomId(), s.roundId()));
        String secondJob = activeJobId(s.roundId());
        assertThat(secondJob).isNotBlank().isNotEqualTo(s.jobId());
        doThrow(new DecisionException(FailureEnum.TIMEOUT, true)).when(gateway).decide(any());

        worker.runOnce();

        assertThat(jobStatus(secondJob)).isEqualTo("FAILED");
        assertThat(jobError(secondJob)).isEqualTo("TIMEOUT");
        assertThat(phase(s.roundId())).isEqualTo("FAILED");
        assertThat(failure(s.roundId())).isEqualTo("TIMEOUT");
        assertThat(canRetry(s.roundId())).isFalse();
        assertThat(activeJobId(s.roundId())).isNull();
        assertThat(proposalJson(s.roundId())).isNull();
        assertThat(answerCount(s.roundId())).isZero();
        assertThat(eventCount(s.roomId(), s.roundId(), "FAILED")).isEqualTo(2);
        assertThat(eventCount(s.roomId(), s.roundId(), "PUBLISHED")).isZero();
        assertThat(eventCount(s.roomId(), s.roundId(), "DECIDING")).isEqualTo(2);
        verify(gateway, times(2)).decide(any());
    }

    @Test
    void workerMapsDataLossToInvalidResultWithoutPublishing() {
        Setup s = setup();
        doThrow(new DecisionException(FailureEnum.INVALID_RESULT, true)).when(gateway).decide(any());

        worker.runOnce();

        assertThat(jobStatus(s.jobId())).isEqualTo("FAILED");
        assertThat(jobError(s.jobId())).isEqualTo("INVALID_RESULT");
        assertThat(phase(s.roundId())).isEqualTo("FAILED");
        assertThat(failure(s.roundId())).isEqualTo("INVALID_RESULT");
        assertThat(canRetry(s.roundId())).isTrue();
        assertThat(activeJobId(s.roundId())).isNull();
        assertThat(proposalJson(s.roundId())).isNull();
        assertThat(answerCount(s.roundId())).isEqualTo(1);
        assertThat(eventCount(s.roomId(), s.roundId(), "PUBLISHED")).isZero();
        assertThat(eventCount(s.roomId(), s.roundId(), "FAILED")).isEqualTo(1);

        roundCommands.retryDecision(new RoundCommand(s.owner().id(), s.roomId(), s.roundId()));
        String secondJob = activeJobId(s.roundId());
        assertThat(secondJob).isNotBlank().isNotEqualTo(s.jobId());
        doThrow(new DecisionException(FailureEnum.INVALID_RESULT, true)).when(gateway).decide(any());

        worker.runOnce();

        assertThat(jobStatus(secondJob)).isEqualTo("FAILED");
        assertThat(jobError(secondJob)).isEqualTo("INVALID_RESULT");
        assertThat(phase(s.roundId())).isEqualTo("FAILED");
        assertThat(failure(s.roundId())).isEqualTo("INVALID_RESULT");
        assertThat(canRetry(s.roundId())).isFalse();
        assertThat(activeJobId(s.roundId())).isNull();
        assertThat(proposalJson(s.roundId())).isNull();
        assertThat(answerCount(s.roundId())).isZero();
        assertThat(eventCount(s.roomId(), s.roundId(), "PUBLISHED")).isZero();
        assertThat(eventCount(s.roomId(), s.roundId(), "FAILED")).isEqualTo(2);
        verify(gateway, times(2)).decide(any());
    }

    @Test
    void grpcGatewayMapsStubDeadlineExceededAndDataLossWithoutLeakingDetails() {
        String secret = "upstream-secret-description-do-not-leak";
        for (var scenario : List.of(
                new StatusScenario(Status.Code.DEADLINE_EXCEEDED, FailureEnum.TIMEOUT),
                new StatusScenario(Status.Code.DATA_LOSS, FailureEnum.INVALID_RESULT))) {
            DecisionServiceBlockingStub stub = mock(DecisionServiceBlockingStub.class);
            when(stub.withDeadlineAfter(50, TimeUnit.SECONDS)).thenReturn(stub);
            when(stub.decide(any(DecisionRequest.class)))
                    .thenThrow(Status.fromCode(scenario.code()).withDescription(secret).asRuntimeException());
            var grpc = new GrpcDecisionGateway(stub, 50);

            assertThatThrownBy(() -> grpc.decide(sampleInput()))
                    .isInstanceOfSatisfying(DecisionException.class, error -> {
                        assertThat(error.failure()).isEqualTo(scenario.failure());
                        assertThat(error.canRetry(1)).isTrue();
                        assertThat(error.canRetry(2)).isFalse();
                        assertThat(error.getMessage()).isEqualTo(scenario.failure().name());
                        assertThat(error.getMessage()).doesNotContain(secret);
                        assertThat(error.getCause()).isNull();
                    });
            verify(stub).withDeadlineAfter(50, TimeUnit.SECONDS);
            verify(stub).decide(any(DecisionRequest.class));
        }
    }

    private record StatusScenario(Status.Code code, FailureEnum failure) {}

    private DecisionInput sampleInput() {
        return new DecisionInput("job-1", "今晚去哪吃", "",
                new Questionnaire(List.of(new Questionnaire.Section("want", "想要的"))),
                List.of(List.of(new Questionnaire.Entry("want", "清淡"))),
                Instant.parse("2030-01-15T00:00:00Z"));
    }
}
