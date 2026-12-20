package com.howtosay.business;

import com.howtosay.business.common.error.BusinessException;
import com.howtosay.business.common.error.ErrorCodeEnum;
import com.howtosay.business.modules.room.app.cmd.RoomCommandService;
import com.howtosay.business.modules.room.app.query.RoomQueryService;
import com.howtosay.business.modules.room.dto.cmd.RoomCommand;
import com.howtosay.business.modules.room.dto.query.RoomQuery;
import com.howtosay.business.modules.room.dto.result.ApplicationResult;
import com.howtosay.business.modules.room.enums.DepartureEnum;
import com.howtosay.business.modules.room.enums.RequestStatusEnum;
import com.howtosay.business.modules.room.enums.ReviewEnum;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.fail;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/hts_business_test?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true",
        "spring.flyway.enabled=true",
        "agent.mode=stub",
        "JWT_SECRET=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "ANSWER_REUSE_KEY=BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=",
        "hts.decision.scheduler.enabled=false"
})
class D10D2ConcurrencyGapIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired RoomCommandService roomCommands;
    @Autowired RoomQueryService roomQueries;

    record TestUser(String id, String username) {}
    record SeedData(String roundId, String jobId) {}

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

    private Integer activeMemberCount(String roomId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM room_members WHERE room_id = ? AND left_at IS NULL",
                Integer.class, roomId);
    }

    private Integer revision(String roomId) {
        return jdbc.queryForObject("SELECT revision FROM rooms WHERE room_id = ?", Integer.class, roomId);
    }

    private Long lastEventSeq(String roomId) {
        return jdbc.queryForObject("SELECT last_event_seq FROM rooms WHERE room_id = ?", Long.class, roomId);
    }

    private SeedData seedActiveRoundData(String roomId, String reuseUserId) {
        String roundId = "r-" + UUID.randomUUID();
        String jobId = "job-" + UUID.randomUUID();
        jdbc.update("""
                INSERT INTO rounds(id, room_id, number, phase, goal, config_json, prompt_rev, notice_rev, eligible_count)
                VALUES(?, ?, 1, 'DECIDING', '今晚去哪吃', ?, 0, 0, 3)
                """, roundId, roomId,
                "{\"prompt\":\"\",\"notice\":\"\",\"sections\":[{\"key\":\"want\",\"title\":\"想要的\"}],\"collect_seconds\":300}");
        jdbc.update("UPDATE rooms SET current_round_id = ? WHERE room_id = ?", roundId, roomId);
        jdbc.update("INSERT INTO decision_jobs(job_id, round_id, attempt, status) VALUES(?, ?, 1, 'PENDING')",
                jobId, roundId);
        jdbc.update("UPDATE rounds SET active_job_id = ? WHERE id = ?", jobId, roundId);
        jdbc.update("INSERT INTO answers(id, round_id, entries_json) VALUES(?, ?, '{}')",
                "a-" + roundId, roundId);
        jdbc.update("INSERT INTO ballots(id, round_id, choice) VALUES(?, ?, 'YES')",
                "b-" + roundId, roundId);
        jdbc.update("""
                INSERT INTO answer_reuse(room_id, user_id, membership_epoch, source_round_id, ciphertext)
                VALUES(?, ?, 1, ?, ?)
                """, roomId, reuseUserId, roundId, new byte[]{1});
        return new SeedData(roundId, jobId);
    }

    private List<Object> runConcurrently(List<Callable<Object>> tasks) throws Exception {
        CyclicBarrier barrier = new CyclicBarrier(tasks.size());
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        try {
            List<Future<Object>> futures = new ArrayList<>();
            for (Callable<Object> task : tasks) {
                futures.add(pool.submit(() -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    try {
                        return task.call();
                    } catch (Exception error) {
                        return error;
                    }
                }));
            }
            List<Object> results = new ArrayList<>();
            for (Future<Object> future : futures) {
                results.add(future.get(30, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private void assertDissolvedCleanup(String roomId, SeedData seed, TestUser owner) {
        assertThat(jdbc.queryForObject("SELECT dissolved_at FROM rooms WHERE room_id = ?",
                Object.class, roomId)).isNotNull();
        assertThat(jdbc.queryForObject("SELECT code FROM rooms WHERE room_id = ?", String.class, roomId)).isNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM join_requests WHERE room_id = ?",
                Integer.class, roomId)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM join_requests WHERE room_id = ? AND status = 'PENDING'",
                Integer.class, roomId)).isZero();
        assertThat(jdbc.queryForObject("SELECT active_job_id FROM rounds WHERE id = ?",
                String.class, seed.roundId())).isNull();
        assertThat(jdbc.queryForObject("SELECT status FROM decision_jobs WHERE job_id = ?",
                String.class, seed.jobId())).isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM answers WHERE round_id = ?",
                Integer.class, seed.roundId())).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ballots WHERE round_id = ?",
                Integer.class, seed.roundId())).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM answer_reuse WHERE room_id = ?",
                Integer.class, roomId)).isZero();
        assertThatThrownBy(() -> roomQueries.getRoom(new RoomQuery(owner.id(), roomId)))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.code()).isEqualTo(ErrorCodeEnum.DISSOLVED));
    }

    @Test
    void concurrentApplyReusesSinglePendingRequest() throws Exception {
        TestUser owner = user("owner");
        TestUser b = user("memberb");
        String roomId = roomCommands.createRoom(owner.id(), "今晚去哪吃");

        Callable<Object> apply = () -> roomCommands.applyToRoom(new RoomCommand(b.id(), roomId));
        List<Callable<Object>> tasks = new ArrayList<>();
        for (int i = 0; i < 5; i++) tasks.add(apply);
        List<Object> results = runConcurrently(tasks);

        assertThat(results).hasSize(5);
        List<ApplicationResult> applications = new ArrayList<>();
        for (Object result : results) {
            assertThat(result).isNotInstanceOf(Throwable.class);
            Optional<?> optional = (Optional<?>) result;
            assertThat(optional).isPresent();
            applications.add((ApplicationResult) optional.get());
        }
        assertThat(applications).allSatisfy(app ->
                assertThat(app.status()).isEqualTo(RequestStatusEnum.PENDING));
        assertThat(applications).extracting(ApplicationResult::requestId)
                .containsOnly(applications.getFirst().requestId());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM join_requests WHERE room_id = ?",
                Integer.class, roomId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM join_requests WHERE room_id = ? AND user_id = ? AND status = 'PENDING'
                """, Integer.class, roomId, b.id())).isEqualTo(1);
        assertThat(activeMemberCount(roomId)).isEqualTo(1);
        assertThat(revision(roomId)).isZero();
    }

    @Test
    void concurrentJoinBySameCodeGrantsMembershipOnce() throws Exception {
        TestUser owner = user("owner");
        TestUser c = user("memberc");
        TestUser b = user("memberb");
        String roomId = roomCommands.createRoom(owner.id(), "今晚去哪吃");
        String code = codeOf(roomId);
        roomCommands.joinRoom(c.id(), code);
        int revisionBefore = revision(roomId);
        long seqBefore = lastEventSeq(roomId);

        List<Object> results = runConcurrently(List.of(
                () -> roomCommands.joinRoom(b.id(), code),
                () -> roomCommands.joinRoom(b.id(), code)));

        assertThat(results).allSatisfy(result -> assertThat(result).isEqualTo(roomId));
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM room_members WHERE room_id = ? AND user_id = ?
                """, Integer.class, roomId, b.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT membership_epoch FROM room_members WHERE room_id = ? AND user_id = ?
                """, Long.class, roomId, b.id())).isEqualTo(1L);
        assertThat(jdbc.queryForObject("""
                SELECT left_at FROM room_members WHERE room_id = ? AND user_id = ?
                """, Object.class, roomId, b.id())).isNull();
        assertThat(activeMemberCount(roomId)).isEqualTo(3);
        assertThat(revision(roomId)).isEqualTo(revisionBefore + 1);
        assertThat(lastEventSeq(roomId)).isEqualTo(seqBefore);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM join_requests WHERE room_id = ?",
                Integer.class, roomId)).isZero();
    }

    @Test
    void concurrentApproveResolvesRequestOnce() throws Exception {
        TestUser owner = user("owner");
        TestUser b = user("memberb");
        String roomId = roomCommands.createRoom(owner.id(), "今晚去哪吃");
        ApplicationResult pending = roomCommands.applyToRoom(new RoomCommand(b.id(), roomId)).orElseThrow();
        int revisionBefore = revision(roomId);

        List<Object> results = runConcurrently(List.of(
                () -> roomCommands.reviewRequest(new RoomCommand(owner.id(), roomId),
                        pending.requestId(), ReviewEnum.APPROVE),
                () -> roomCommands.reviewRequest(new RoomCommand(owner.id(), roomId),
                        pending.requestId(), ReviewEnum.APPROVE)));

        List<ApplicationResult> successes = new ArrayList<>();
        List<BusinessException> failures = new ArrayList<>();
        for (Object result : results) {
            if (result instanceof ApplicationResult application) {
                successes.add(application);
            } else if (result instanceof BusinessException error) {
                failures.add(error);
            } else {
                fail("unexpected review result: " + result);
            }
        }
        assertThat(successes).hasSize(1);
        assertThat(successes.getFirst().status()).isEqualTo(RequestStatusEnum.APPROVED);
        assertThat(failures).hasSize(1);
        assertThat(failures.getFirst().code()).isEqualTo(ErrorCodeEnum.REQUEST_RESOLVED);

        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM room_members WHERE room_id = ? AND user_id = ?
                """, Integer.class, roomId, b.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT membership_epoch FROM room_members WHERE room_id = ? AND user_id = ?
                """, Long.class, roomId, b.id())).isEqualTo(1L);
        assertThat(activeMemberCount(roomId)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT status FROM join_requests WHERE request_id = ?",
                String.class, pending.requestId())).isEqualTo("APPROVED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM join_requests WHERE room_id = ?",
                Integer.class, roomId)).isEqualTo(1);
        assertThat(revision(roomId)).isEqualTo(revisionBefore + 1);
        assertThat(lastEventSeq(roomId)).isZero();
    }

    @Test
    void dissolveRacesJoinWithControlledOutcomeAndCleanup() throws Exception {
        TestUser owner = user("owner");
        TestUser existing = user("existing");
        TestUser joiner = user("joiner");
        String roomId = roomCommands.createRoom(owner.id(), "今晚去哪吃");
        String code = codeOf(roomId);
        roomCommands.joinRoom(existing.id(), code);
        SeedData seed = seedActiveRoundData(roomId, owner.id());

        List<Object> results = runConcurrently(List.of(
                () -> roomCommands.leaveRoom(new RoomCommand(owner.id(), roomId)),
                () -> roomCommands.joinRoom(joiner.id(), code)));

        assertThat(results.get(0)).isEqualTo(DepartureEnum.DISSOLVED);
        Object joinResult = results.get(1);
        if (joinResult instanceof Throwable error) {
            assertThat(error).isInstanceOfSatisfying(BusinessException.class, business ->
                    assertThat(business.code()).isIn(ErrorCodeEnum.CODE_EXPIRED, ErrorCodeEnum.DISSOLVED));
            assertThat(jdbc.queryForObject("""
                    SELECT COUNT(*) FROM room_members WHERE room_id = ? AND user_id = ?
                    """, Integer.class, roomId, joiner.id())).isZero();
        } else {
            assertThat(joinResult).isEqualTo(roomId);
            assertThat(jdbc.queryForObject("""
                    SELECT COUNT(*) FROM room_members WHERE room_id = ? AND user_id = ?
                    """, Integer.class, roomId, joiner.id())).isEqualTo(1);
            assertThatThrownBy(() -> roomQueries.getRoom(new RoomQuery(joiner.id(), roomId)))
                    .isInstanceOfSatisfying(BusinessException.class,
                            failure -> assertThat(failure.code()).isEqualTo(ErrorCodeEnum.DISSOLVED));
        }
        assertDissolvedCleanup(roomId, seed, owner);
    }

    @Test
    void dissolveRacesApplyWithControlledOutcomeAndCleanup() throws Exception {
        TestUser owner = user("owner");
        TestUser applicant = user("applicant");
        String roomId = roomCommands.createRoom(owner.id(), "今晚去哪吃");
        SeedData seed = seedActiveRoundData(roomId, owner.id());

        List<Object> results = runConcurrently(List.of(
                () -> roomCommands.leaveRoom(new RoomCommand(owner.id(), roomId)),
                () -> roomCommands.applyToRoom(new RoomCommand(applicant.id(), roomId))));

        assertThat(results.get(0)).isEqualTo(DepartureEnum.DISSOLVED);
        Object applyResult = results.get(1);
        if (applyResult instanceof Throwable error) {
            assertThat(error).isInstanceOfSatisfying(BusinessException.class, business ->
                    assertThat(business.code()).isEqualTo(ErrorCodeEnum.DISSOLVED));
        } else {
            assertThat(applyResult).isInstanceOf(Optional.class);
            Optional<?> optional = (Optional<?>) applyResult;
            assertThat(optional).isPresent();
            assertThat(((ApplicationResult) optional.get()).status()).isEqualTo(RequestStatusEnum.PENDING);
        }
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM room_members WHERE room_id = ? AND user_id = ?
                """, Integer.class, roomId, applicant.id())).isZero();
        assertDissolvedCleanup(roomId, seed, owner);
    }

    @Test
    void dissolveRacesReviewWithControlledOutcomeAndCleanup() throws Exception {
        TestUser owner = user("owner");
        TestUser applicant = user("applicant");
        String roomId = roomCommands.createRoom(owner.id(), "今晚去哪吃");
        ApplicationResult pending = roomCommands.applyToRoom(new RoomCommand(applicant.id(), roomId)).orElseThrow();
        SeedData seed = seedActiveRoundData(roomId, owner.id());

        List<Object> results = runConcurrently(List.of(
                () -> roomCommands.leaveRoom(new RoomCommand(owner.id(), roomId)),
                () -> roomCommands.reviewRequest(new RoomCommand(owner.id(), roomId),
                        pending.requestId(), ReviewEnum.APPROVE)));

        assertThat(results.get(0)).isEqualTo(DepartureEnum.DISSOLVED);
        Object reviewResult = results.get(1);
        if (reviewResult instanceof Throwable error) {
            assertThat(error).isInstanceOfSatisfying(BusinessException.class, business ->
                    assertThat(business.code()).isIn(ErrorCodeEnum.DISSOLVED, ErrorCodeEnum.REQUEST_RESOLVED));
            assertThat(jdbc.queryForObject("""
                    SELECT COUNT(*) FROM room_members WHERE room_id = ? AND user_id = ?
                    """, Integer.class, roomId, applicant.id())).isZero();
        } else {
            assertThat(reviewResult).isInstanceOfSatisfying(ApplicationResult.class, application ->
                    assertThat(application.status()).isEqualTo(RequestStatusEnum.APPROVED));
            assertThat(jdbc.queryForObject("""
                    SELECT COUNT(*) FROM room_members WHERE room_id = ? AND user_id = ?
                    """, Integer.class, roomId, applicant.id())).isEqualTo(1);
            assertThatThrownBy(() -> roomQueries.getRoom(new RoomQuery(applicant.id(), roomId)))
                    .isInstanceOfSatisfying(BusinessException.class,
                            failure -> assertThat(failure.code()).isEqualTo(ErrorCodeEnum.DISSOLVED));
        }
        assertDissolvedCleanup(roomId, seed, owner);
    }
}
