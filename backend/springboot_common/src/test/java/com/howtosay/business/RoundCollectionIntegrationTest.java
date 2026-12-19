package com.howtosay.business;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.howtosay.business.common.error.BusinessException;
import com.howtosay.business.common.error.ErrorCodeEnum;
import com.howtosay.business.infrastructure.security.SessionTokens;
import com.howtosay.business.modules.room.app.cmd.RoomCommandService;
import com.howtosay.business.modules.room.app.query.RoomQueryService;
import com.howtosay.business.modules.room.dto.cmd.RoomCommand;
import com.howtosay.business.modules.room.dto.query.RoomQuery;
import com.howtosay.business.modules.room.dto.view.RoomView;
import com.howtosay.business.modules.round.app.cmd.RoundCommandService;
import com.howtosay.business.modules.round.assembler.RoundCommandAssembler;
import com.howtosay.business.modules.round.domain.value.Questionnaire;
import com.howtosay.business.modules.round.dto.req.StartRoundRequest;
import com.howtosay.business.modules.round.infrastructure.security.AnswerReuseCipher;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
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
        "ANSWER_REUSE_KEY=BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB="
})
@AutoConfigureMockMvc
class RoundCollectionIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired RoomCommandService roomCommands;
    @Autowired RoomQueryService roomQueries;
    @Autowired RoundCommandService roundCommands;
    @Autowired AnswerReuseCipher reuseCipher;
    @Autowired ObjectMapper json;
    @Autowired SessionTokens tokens;
    @Autowired MockMvc mvc;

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

    private void addMember(String roomId, String userId) {
        jdbc.update("INSERT INTO room_members(room_id, user_id, membership_epoch, joined_after_seq) "
                + "VALUES(?, ?, 1, 0)", roomId, userId);
    }

    private String openRoom(TestUser owner, TestUser... others) {
        String roomId = roomCommands.createRoom(owner.id(), "今晚去哪吃");
        for (TestUser other : others) addMember(roomId, other.id());
        return roomId;
    }

    private List<StartRoundRequest.Section> sections() {
        return List.of(new StartRoundRequest.Section("want", "想要的"),
                new StartRoundRequest.Section("avoid", "不想要的"));
    }

    private void startRound(TestUser owner, String roomId, String previousRoundId, String expectedGoal,
                            String prompt, String notice, int collectSeconds) {
        var request = new StartRoundRequest(previousRoundId, expectedGoal,
                new StartRoundRequest.Config(prompt, notice, sections(), collectSeconds));
        roundCommands.startRound(RoundCommandAssembler.start(owner.id(), roomId, request));
    }

    private String currentRoundId(String roomId) {
        return jdbc.queryForObject("SELECT current_round_id FROM rooms WHERE room_id = ?", String.class, roomId);
    }

    private List<Questionnaire.Entry> entries(String want, String avoid) {
        return List.of(new Questionnaire.Entry("want", want), new Questionnaire.Entry("avoid", avoid));
    }

    private String bearer(String userId) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        return "Bearer " + tokens.issue(userId, now, now.plus(1, ChronoUnit.HOURS));
    }

    private void assertBusiness(Runnable action, ErrorCodeEnum code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.code()).isEqualTo(code));
    }

    @Test
    void startRoundFreezesMembersWritesConfigEventsAndGoalSnapshot() {
        TestUser owner = user("owner");
        TestUser b = user("memberb");
        TestUser c = user("memberc");
        String roomId = openRoom(owner, b, c);

        startRound(owner, roomId, null, "今晚去哪吃", " 注意通知 ", "公告内容", 300);

        String roundId = currentRoundId(roomId);
        assertThat(roundId).isNotBlank();
        assertThat(jdbc.queryForObject("SELECT goal FROM rooms WHERE room_id = ?", String.class, roomId))
                .isEqualTo("今晚去哪吃");
        assertThat(jdbc.queryForObject("SELECT revision FROM rooms WHERE room_id = ?", Integer.class, roomId))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT last_event_seq FROM rooms WHERE room_id = ?", Long.class, roomId))
                .isEqualTo(3L);
        assertThat(jdbc.queryForObject("SELECT phase FROM rounds WHERE id = ?", String.class, roundId))
                .isEqualTo("COLLECTING");
        assertThat(jdbc.queryForObject("SELECT goal FROM rounds WHERE id = ?", String.class, roundId))
                .isEqualTo("今晚去哪吃");
        assertThat(jdbc.queryForObject("SELECT prompt_rev FROM rounds WHERE id = ?", Integer.class, roundId))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT notice_rev FROM rounds WHERE id = ?", Integer.class, roundId))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT eligible_count FROM rounds WHERE id = ?", Integer.class, roundId))
                .isEqualTo(3);
        assertThat(jdbc.queryForObject(
                "SELECT TIMESTAMPDIFF(MICROSECOND, UTC_TIMESTAMP(6), deadline_at) FROM rounds WHERE id = ?",
                Long.class, roundId)).isBetween(298_000_000L, 300_000_000L);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM round_members WHERE round_id = ?
                AND membership_epoch = 1 AND submitted = FALSE AND voted = FALSE
                """, Integer.class, roundId)).isEqualTo(3);
        assertThat(jdbc.queryForList("SELECT kind FROM room_events WHERE room_id = ? ORDER BY seq",
                String.class, roomId)).containsExactly("PROMPT", "NOTICE", "COLLECTING");
        assertThat(jdbc.queryForObject("SELECT text FROM room_events WHERE room_id = ? AND seq = 1",
                String.class, roomId)).isEqualTo("群主设置了公开提示词：注意通知");
        assertThat(jdbc.queryForObject("SELECT text FROM room_events WHERE room_id = ? AND seq = 2",
                String.class, roomId)).isEqualTo("群主设置了公告：公告内容");
        assertThat(jdbc.queryForObject("SELECT text FROM room_events WHERE room_id = ? AND seq = 3",
                String.class, roomId)).isEqualTo("第 1 轮开始收集意见 · 今晚去哪吃");

        RoomView view = roomQueries.getRoom(new RoomQuery(owner.id(), roomId));
        assertThat(view.shared().current().phase().name()).isEqualTo("COLLECTING");
        assertThat(view.shared().current().prompt()).isEqualTo("注意通知");
        assertThat(view.shared().current().notice()).isEqualTo("公告内容");
        assertThat(view.shared().current().deadlineAt()).isNotNull();
    }

    @Test
    void startRoundRejectsInvalidStateWithoutWrites() {
        TestUser owner = user("owner");
        TestUser b = user("memberb");
        String roomId = openRoom(owner, b); // only 2 members

        assertBusiness(() -> startRound(owner, roomId, null, "今晚去哪吃", "", "", 300),
                ErrorCodeEnum.TOO_FEW_MEMBERS);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM rounds", Integer.class)).isZero();

        TestUser c = user("memberc");
        addMember(roomId, c.id());
        assertBusiness(() -> startRound(b, roomId, null, "今晚去哪吃", "", "", 300),
                ErrorCodeEnum.FORBIDDEN);
        assertBusiness(() -> startRound(owner, roomId, null, "错误目标", "", "", 300),
                ErrorCodeEnum.GOAL_CHANGED);

        startRound(owner, roomId, null, "今晚去哪吃", "", "", 300);
        String firstRound = currentRoundId(roomId);
        assertBusiness(() -> startRound(owner, roomId, firstRound, "今晚去哪吃", "", "", 300),
                ErrorCodeEnum.BAD_PHASE);
        assertBusiness(() -> startRound(owner, roomId, "missing-round", "今晚去哪吃", "", "", 300),
                ErrorCodeEnum.STALE_ROUND);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM rounds", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT last_event_seq FROM rooms WHERE room_id = ?", Long.class, roomId))
                .isEqualTo(1L);
    }

    @Test
    void nextRoundUsesGoalSnapshotAndOnlyEmitsChangedDescriptions() {
        TestUser owner = user("owner");
        TestUser b = user("memberb");
        TestUser c = user("memberc");
        String roomId = openRoom(owner, b, c);
        startRound(owner, roomId, null, "今晚去哪吃", "第一版提示", "第一版公告", 300);
        String first = currentRoundId(roomId);
        jdbc.update("UPDATE rounds SET phase = 'PUBLISHED' WHERE id = ?", first);

        roomCommands.updateGoal(new RoomCommand(owner.id(), roomId), "周末去哪玩");
        startRound(owner, roomId, first, "周末去哪玩", "第一版提示", "第一版公告", 300);
        String second = currentRoundId(roomId);
        assertThat(jdbc.queryForObject("SELECT number FROM rounds WHERE id = ?", Integer.class, second))
                .isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT goal FROM rounds WHERE id = ?", String.class, second))
                .isEqualTo("周末去哪玩");
        assertThat(jdbc.queryForObject("SELECT goal FROM rounds WHERE id = ?", String.class, first))
                .isEqualTo("今晚去哪吃");
        assertThat(jdbc.queryForObject("SELECT prompt_rev FROM rounds WHERE id = ?", Integer.class, second))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT notice_rev FROM rounds WHERE id = ?", Integer.class, second))
                .isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT kind FROM room_events WHERE room_id = ? AND round_id = ? ORDER BY seq",
                String.class, roomId, second)).containsExactly("COLLECTING");
        assertThat(jdbc.queryForObject("SELECT text FROM room_events WHERE room_id = ? AND round_id = ? AND kind = 'COLLECTING'",
                String.class, roomId, second)).isEqualTo("第 2 轮开始收集意见 · 周末去哪玩");

        jdbc.update("UPDATE rounds SET phase = 'CLOSED' WHERE id = ?", second);
        startRound(owner, roomId, second, "周末去哪玩", "第二版提示", "", 120);
        String third = currentRoundId(roomId);
        assertThat(jdbc.queryForObject("SELECT prompt_rev FROM rounds WHERE id = ?", Integer.class, third))
                .isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT notice_rev FROM rounds WHERE id = ?", Integer.class, third))
                .isEqualTo(2);
        assertThat(jdbc.queryForList("SELECT kind FROM room_events WHERE room_id = ? AND round_id = ? ORDER BY seq",
                String.class, roomId, third)).containsExactly("PROMPT", "NOTICE", "COLLECTING");
        assertThat(jdbc.queryForObject("SELECT text FROM room_events WHERE room_id = ? AND round_id = ? AND kind = 'NOTICE'",
                String.class, roomId, third)).isEqualTo("群主已清空公告");
    }

    @Test
    void submitAnswerWritesAnonymousRowsPrivateCopyAndRejectsInvalid() throws Exception {
        TestUser owner = user("owner");
        TestUser b = user("memberb");
        TestUser c = user("memberc");
        String roomId = openRoom(owner, b, c);
        startRound(owner, roomId, null, "今晚去哪吃", "提示", "公告", 300);
        String roundId = currentRoundId(roomId);
        long revision = jdbc.queryForObject("SELECT revision FROM rooms WHERE room_id = ?", Integer.class, roomId);
        long eventSeq = jdbc.queryForObject("SELECT last_event_seq FROM rooms WHERE room_id = ?", Long.class, roomId);

        roundCommands.submitAnswer(
                new com.howtosay.business.modules.round.dto.cmd.RoundCommand(owner.id(), roomId, roundId),
                entries("清淡", ""));

        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM round_members WHERE round_id = ? AND user_id = ? AND submitted = TRUE
                """, Integer.class, roundId, owner.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT entries_json FROM answers WHERE round_id = ?",
                String.class, roundId)).contains("\"want\"").contains("清淡");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM answers WHERE round_id = ?", Integer.class, roundId))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT revision FROM rooms WHERE room_id = ?", Integer.class, roomId))
                .isEqualTo((int) revision);
        assertThat(jdbc.queryForObject("SELECT last_event_seq FROM rooms WHERE room_id = ?", Long.class, roomId))
                .isEqualTo(eventSeq);
        assertThat(jdbc.queryForMap("SELECT * FROM answers WHERE round_id = ?", roundId))
                .containsOnlyKeys("id", "round_id", "entries_json");

        byte[] ciphertext = jdbc.queryForObject("""
                SELECT ciphertext FROM answer_reuse
                WHERE room_id = ? AND user_id = ? AND membership_epoch = 1 AND source_round_id = ?
                """, byte[].class, roomId, owner.id(), roundId);
        byte[] plain = reuseCipher.decrypt(
                new AnswerReuseCipher.Scope(roomId, owner.id(), 1, roundId), ciphertext);
        Map<String, String> copy = json.readValue(plain, new TypeReference<Map<String, String>>() {});
        assertThat(copy).containsEntry("想要的", "清淡").containsEntry("不想要的", "");

        RoomView ownerView = roomQueries.getRoom(new RoomQuery(owner.id(), roomId));
        assertThat(ownerView.submitted()).isTrue();
        assertThat(roomQueries.getRoom(new RoomQuery(b.id(), roomId)).submitted()).isFalse();

        assertBusiness(() -> roundCommands.submitAnswer(
                new com.howtosay.business.modules.round.dto.cmd.RoundCommand(owner.id(), roomId, roundId),
                entries("再次", "")), ErrorCodeEnum.ALREADY_SUBMITTED);
        assertBusiness(() -> roundCommands.submitAnswer(
                new com.howtosay.business.modules.round.dto.cmd.RoundCommand(b.id(), roomId, roundId),
                List.of(new Questionnaire.Entry("want", "只有一题"))), ErrorCodeEnum.INVALID_INPUT);
        assertBusiness(() -> roundCommands.submitAnswer(
                new com.howtosay.business.modules.round.dto.cmd.RoundCommand(b.id(), roomId, roundId),
                entries("a".repeat(301), "")), ErrorCodeEnum.INVALID_INPUT);
        assertBusiness(() -> roundCommands.submitAnswer(
                new com.howtosay.business.modules.round.dto.cmd.RoundCommand(b.id(), roomId, "old-round"),
                entries("x", "")), ErrorCodeEnum.STALE_ROUND);

        TestUser mid = user("mid");
        addMember(roomId, mid.id());
        assertBusiness(() -> roundCommands.submitAnswer(
                new com.howtosay.business.modules.round.dto.cmd.RoundCommand(mid.id(), roomId, roundId),
                entries("x", "")), ErrorCodeEnum.NOT_ELIGIBLE);

        roundCommands.submitAnswer(
                new com.howtosay.business.modules.round.dto.cmd.RoundCommand(c.id(), roomId, roundId),
                entries("", ""));
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM round_members WHERE round_id = ? AND user_id = ? AND submitted = TRUE
                """, Integer.class, roundId, c.id())).isEqualTo(1);
    }

    @Test
    void expiredSubmitClosesCollectionThenReturnsDeadlinePassed() {
        TestUser owner = user("owner");
        TestUser b = user("memberb");
        TestUser c = user("memberc");
        String roomId = openRoom(owner, b, c);
        startRound(owner, roomId, null, "今晚去哪吃", "", "", 300);
        String roundId = currentRoundId(roomId);
        roundCommands.submitAnswer(
                new com.howtosay.business.modules.round.dto.cmd.RoundCommand(b.id(), roomId, roundId),
                entries("先交", ""));
        jdbc.update("UPDATE rounds SET deadline_at = UTC_TIMESTAMP(6) WHERE id = ?", roundId);

        assertBusiness(() -> roundCommands.submitAnswer(
                new com.howtosay.business.modules.round.dto.cmd.RoundCommand(owner.id(), roomId, roundId),
                entries("迟到", "")), ErrorCodeEnum.DEADLINE_PASSED);

        assertThat(jdbc.queryForObject("SELECT phase FROM rounds WHERE id = ?", String.class, roundId))
                .isEqualTo("DECIDING");
        assertThat(jdbc.queryForObject("SELECT collection_closed_at FROM rounds WHERE id = ?",
                Object.class, roundId)).isNotNull();
        String jobId = jdbc.queryForObject("SELECT active_job_id FROM rounds WHERE id = ?", String.class, roundId);
        assertThat(jobId).isNotBlank();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM decision_jobs WHERE job_id = ? AND round_id = ? AND attempt = 1 AND status = 'PENDING'
                """, Integer.class, jobId, roundId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM round_members WHERE round_id = ? AND user_id = ? AND submitted = TRUE
                """, Integer.class, roundId, owner.id())).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM answers WHERE round_id = ?", Integer.class, roundId))
                .isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT kind FROM room_events WHERE room_id = ? AND round_id = ? ORDER BY seq",
                String.class, roomId, roundId)).containsExactly("COLLECTING", "DECIDING");
    }

    @Test
    void endCollectionEmptyVsSubmittedAndCloseIfDue() {
        TestUser owner = user("owner");
        TestUser b = user("memberb");
        TestUser c = user("memberc");
        String roomId = openRoom(owner, b, c);
        startRound(owner, roomId, null, "今晚去哪吃", "", "", 300);
        String roundId = currentRoundId(roomId);
        assertBusiness(() -> roundCommands.endCollection(
                new com.howtosay.business.modules.round.dto.cmd.RoundCommand(b.id(), roomId, roundId)),
                ErrorCodeEnum.FORBIDDEN);
        roundCommands.endCollection(
                new com.howtosay.business.modules.round.dto.cmd.RoundCommand(owner.id(), roomId, roundId));
        assertThat(jdbc.queryForObject("SELECT phase FROM rounds WHERE id = ?", String.class, roundId))
                .isEqualTo("EMPTY");
        assertThat(jdbc.queryForObject("SELECT collection_closed_at FROM rounds WHERE id = ?",
                Object.class, roundId)).isNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM decision_jobs WHERE round_id = ?",
                Integer.class, roundId)).isZero();
        assertThat(jdbc.queryForList("SELECT kind FROM room_events WHERE room_id = ? AND round_id = ? ORDER BY seq",
                String.class, roomId, roundId)).containsExactly("COLLECTING", "EMPTY");
        assertBusiness(() -> roundCommands.endCollection(
                new com.howtosay.business.modules.round.dto.cmd.RoundCommand(owner.id(), roomId, roundId)),
                ErrorCodeEnum.BAD_PHASE);

        TestUser owner2 = user("owner2");
        TestUser b2 = user("memberb2");
        TestUser c2 = user("memberc2");
        String room2 = openRoom(owner2, b2, c2);
        startRound(owner2, room2, null, "今晚去哪吃", "", "", 300);
        String round2 = currentRoundId(room2);
        roundCommands.closeIfDue(room2, round2);
        assertThat(jdbc.queryForObject("SELECT phase FROM rounds WHERE id = ?", String.class, round2))
                .isEqualTo("COLLECTING");
        roundCommands.submitAnswer(
                new com.howtosay.business.modules.round.dto.cmd.RoundCommand(owner2.id(), room2, round2),
                entries("", ""));
        roundCommands.endCollection(
                new com.howtosay.business.modules.round.dto.cmd.RoundCommand(owner2.id(), room2, round2));
        assertThat(jdbc.queryForObject("SELECT phase FROM rounds WHERE id = ?", String.class, round2))
                .isEqualTo("DECIDING");
        assertThat(jdbc.queryForObject("SELECT collection_closed_at FROM rounds WHERE id = ?",
                Object.class, round2)).isNotNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM decision_jobs WHERE round_id = ?",
                Integer.class, round2)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM answers WHERE round_id = ?", Integer.class, round2))
                .isEqualTo(1);
        roundCommands.closeIfDue(room2, round2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM decision_jobs WHERE round_id = ?",
                Integer.class, round2)).isEqualTo(1);
    }

    @Test
    void closeIfDueClosesCollectingRoundAfterDeadline() {
        TestUser owner = user("owner");
        TestUser b = user("memberb");
        TestUser c = user("memberc");
        String roomId = openRoom(owner, b, c);
        startRound(owner, roomId, null, "今晚去哪吃", "", "", 300);
        String roundId = currentRoundId(roomId);
        roundCommands.closeIfDue(roomId, roundId);
        assertThat(jdbc.queryForObject("SELECT phase FROM rounds WHERE id = ?", String.class, roundId))
                .isEqualTo("COLLECTING");
        jdbc.update("UPDATE rounds SET deadline_at = UTC_TIMESTAMP(6) - INTERVAL 1 SECOND WHERE id = ?", roundId);
        roundCommands.closeIfDue(roomId, roundId);
        assertThat(jdbc.queryForObject("SELECT phase FROM rounds WHERE id = ?", String.class, roundId))
                .isEqualTo("EMPTY");
        assertThat(jdbc.queryForList("SELECT kind FROM room_events WHERE room_id = ? AND round_id = ? ORDER BY seq",
                String.class, roomId, roundId)).containsExactly("COLLECTING", "EMPTY");
        roundCommands.closeIfDue(roomId, roundId);
        assertThat(jdbc.queryForObject("SELECT last_event_seq FROM rooms WHERE room_id = ?", Long.class, roomId))
                .isEqualTo(2L);
    }

    @Test
    void concurrentSubmitOnlyCreatesOneAnswer() throws Exception {
        TestUser owner = user("owner");
        TestUser b = user("memberb");
        TestUser c = user("memberc");
        String roomId = openRoom(owner, b, c);
        startRound(owner, roomId, null, "今晚去哪吃", "", "", 300);
        String roundId = currentRoundId(roomId);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Object> first = pool.submit(() -> {
                start.await();
                try {
                    roundCommands.submitAnswer(
                            new com.howtosay.business.modules.round.dto.cmd.RoundCommand(b.id(), roomId, roundId),
                            entries("并发", ""));
                    return "OK";
                } catch (Exception error) {
                    return error;
                }
            });
            Future<Object> second = pool.submit(() -> {
                start.await();
                try {
                    roundCommands.submitAnswer(
                            new com.howtosay.business.modules.round.dto.cmd.RoundCommand(b.id(), roomId, roundId),
                            entries("并发2", ""));
                    return "OK";
                } catch (Exception error) {
                    return error;
                }
            });
            start.countDown();
            Object r1 = first.get();
            Object r2 = second.get();
            assertThat(List.of(r1, r2).stream().filter("OK"::equals).count()).isEqualTo(1);
            assertThat(List.of(r1, r2).stream().filter(result -> result instanceof BusinessException).count())
                    .isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM answers WHERE round_id = ?",
                    Integer.class, roundId)).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void httpRoundEndpointsReturnContractShapes() throws Exception {
        TestUser owner = user("owner");
        TestUser b = user("memberb");
        TestUser c = user("memberc");
        String roomId = openRoom(owner, b, c);
        String body = """
                {"previous_round_id":null,"expected_goal":"今晚去哪吃",
                 "config":{"prompt":"提示","notice":"公告",
                 "sections":[{"key":"want","title":"想要的"},{"key":"avoid","title":"不想要的"}],
                 "collect_seconds":300}}
                """;
        mvc.perform(post("/api/v1/rooms/" + roomId + "/rounds")
                        .header("Authorization", bearer(owner.id()))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.current.phase").value("COLLECTING"))
                .andExpect(jsonPath("$.current.config.prompt").value("提示"))
                .andExpect(jsonPath("$.current.submitted").value(false))
                .andExpect(jsonPath("$.current.eligible").value(true));

        String roundId = currentRoundId(roomId);
        mvc.perform(post("/api/v1/rooms/" + roomId + "/rounds/" + roundId + "/answers")
                        .header("Authorization", bearer(b.id()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"entries\":[{\"key\":\"want\",\"text\":\"清淡\"},{\"key\":\"avoid\",\"text\":\"\"}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.current.submitted").value(true));

        mvc.perform(post("/api/v1/rooms/" + roomId + "/rounds/" + roundId + "/end-collection")
                        .header("Authorization", bearer(owner.id())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.current.phase").value("DECIDING"))
                .andExpect(jsonPath("$.current.deadline_at").value(org.hamcrest.Matchers.nullValue()));

        mvc.perform(post("/api/v1/rooms/" + roomId + "/rounds")
                        .header("Authorization", bearer(owner.id()))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_ROUND"));
    }
}
