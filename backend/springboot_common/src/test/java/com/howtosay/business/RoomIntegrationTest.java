package com.howtosay.business;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.howtosay.business.common.error.BusinessException;
import com.howtosay.business.common.error.ErrorCodeEnum;
import com.howtosay.business.infrastructure.security.SessionTokens;
import com.howtosay.business.modules.room.app.cmd.RoomCommandService;
import com.howtosay.business.modules.room.app.query.RoomQueryService;
import com.howtosay.business.modules.room.dto.cmd.RoomCommand;
import com.howtosay.business.modules.room.dto.query.RoomQuery;
import com.howtosay.business.modules.room.dto.result.ApplicationResult;
import com.howtosay.business.modules.room.dto.view.DirectoryView;
import com.howtosay.business.modules.room.dto.view.RoomView;
import com.howtosay.business.modules.room.enums.DepartureEnum;
import com.howtosay.business.modules.room.enums.RequestStatusEnum;
import com.howtosay.business.modules.room.enums.ReviewEnum;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/hts_business_test?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true",
        "spring.flyway.enabled=true",
        "agent.mode=stub",
        "JWT_SECRET=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "ANSWER_REUSE_KEY=BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB="
})
@AutoConfigureMockMvc
class RoomIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired RoomCommandService commands;
    @Autowired RoomQueryService queries;
    @Autowired SessionTokens tokens;
    @Autowired ObjectMapper json;

    record TestUser(String id, String username) {}

    @BeforeEach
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

    private String bearer(String userId) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        return "Bearer " + tokens.issue(userId, now, now.plus(1, ChronoUnit.HOURS));
    }

    private String codeOf(String roomId) {
        return jdbc.queryForObject("SELECT code FROM rooms WHERE room_id = ?", String.class, roomId);
    }

    private String seedRound(String roomId, String goal) {
        String roundId = "r-" + UUID.randomUUID();
        jdbc.update("""
                INSERT INTO rounds(id, room_id, number, phase, goal, config_json, prompt_rev, notice_rev, eligible_count)
                VALUES(?, ?, 1, 'PUBLISHED', ?, ?, 0, 0, 3)
                """, roundId, roomId, goal,
                "{\"prompt\":\"\",\"notice\":\"\",\"sections\":[{\"key\":\"want\",\"title\":\"想要的\"}],\"collect_seconds\":300}");
        return roundId;
    }

    @Test
    void createRoomPersistsOwnerMemberCodeAndExpiry() {
        TestUser owner = user("owner");
        String roomId = commands.createRoom(owner.id(), "  今晚去哪吃  ");

        assertThat(jdbc.queryForObject("SELECT goal FROM rooms WHERE room_id = ?", String.class, roomId))
                .isEqualTo("今晚去哪吃");
        assertThat(jdbc.queryForObject("SELECT owner_id FROM rooms WHERE room_id = ?", String.class, roomId))
                .isEqualTo(owner.id());
        assertThat(codeOf(roomId)).matches("[0-9]{6}");
        assertThat(jdbc.queryForObject(
                "SELECT TIMESTAMPDIFF(MICROSECOND, UTC_TIMESTAMP(6), code_expires_at) FROM rooms WHERE room_id = ?",
                Long.class, roomId)).isBetween(298_000_000L, 300_000_000L);
        assertThat(jdbc.queryForObject("SELECT revision FROM rooms WHERE room_id = ?", Integer.class, roomId))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT current_round_id FROM rooms WHERE room_id = ?", String.class, roomId))
                .isNull();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM room_members
                WHERE room_id = ? AND user_id = ? AND membership_epoch = 1 AND left_at IS NULL AND joined_after_seq = 0
                """, Integer.class, roomId, owner.id())).isEqualTo(1);

        RoomView room = queries.getRoom(new RoomQuery(owner.id(), roomId));
        assertThat(room.role().name()).isEqualTo("OWNER");
        assertThat(room.shared().memberCount()).isEqualTo(1);
        assertThat(room.shared().goal()).isEqualTo("今晚去哪吃");
        assertThat(room.code()).matches("[0-9]{6}");
        assertThat(room.shared().current()).isNull();
    }

    @Test
    void invalidGoalDoesNotCreateRoom() {
        TestUser owner = user("owner");
        for (String invalid : new String[]{" ", "a".repeat(501)}) {
            assertThatThrownBy(() -> commands.createRoom(owner.id(), invalid))
                    .isInstanceOfSatisfying(BusinessException.class,
                            error -> assertThat(error.code()).isEqualTo(ErrorCodeEnum.INVALID_INPUT));
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM rooms", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM room_members", Integer.class)).isZero();
    }

    @Test
    void updateGoalOnlyOwnerAndKeepsRoundGoal() {
        TestUser owner = user("owner");
        TestUser member = user("member");
        String roomId = commands.createRoom(owner.id(), "今晚去哪吃");
        String roundId = seedRound(roomId, "旧目标");
        jdbc.update("UPDATE rooms SET current_round_id = ? WHERE room_id = ?", roundId, roomId);

        commands.updateGoal(new RoomCommand(owner.id(), roomId), "  周末去哪玩  ");
        assertThat(jdbc.queryForObject("SELECT goal FROM rooms WHERE room_id = ?", String.class, roomId))
                .isEqualTo("周末去哪玩");
        assertThat(jdbc.queryForObject("SELECT revision FROM rooms WHERE room_id = ?", Integer.class, roomId))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT goal FROM rounds WHERE id = ?", String.class, roundId))
                .isEqualTo("旧目标");

        assertThatThrownBy(() -> commands.updateGoal(new RoomCommand(member.id(), roomId), "新目标"))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.code()).isEqualTo(ErrorCodeEnum.FORBIDDEN));
        assertThat(jdbc.queryForObject("SELECT goal FROM rooms WHERE room_id = ?", String.class, roomId))
                .isEqualTo("周末去哪玩");
    }

    @Test
    void joinByCodeIsIdempotentAndEnforcesStrictExpiry() {
        TestUser owner = user("owner");
        TestUser b = user("memberb");
        String roomId = commands.createRoom(owner.id(), "今晚去哪吃");
        String code = codeOf(roomId);

        commands.joinRoom(b.id(), code);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM room_members WHERE room_id = ? AND left_at IS NULL",
                Integer.class, roomId)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT revision FROM rooms WHERE room_id = ?", Integer.class, roomId))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT membership_epoch FROM room_members WHERE room_id = ? AND user_id = ?
                """, Long.class, roomId, b.id())).isEqualTo(1);

        commands.joinRoom(b.id(), code);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM room_members WHERE room_id = ?",
                Integer.class, roomId)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT revision FROM rooms WHERE room_id = ?", Integer.class, roomId))
                .isEqualTo(1);

        TestUser c = user("memberc");
        jdbc.update("UPDATE rooms SET code_expires_at = UTC_TIMESTAMP(6) WHERE room_id = ?", roomId);
        assertThatThrownBy(() -> commands.joinRoom(c.id(), code))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.code()).isEqualTo(ErrorCodeEnum.CODE_EXPIRED));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM room_members WHERE room_id = ?",
                Integer.class, roomId)).isEqualTo(2);

        RoomView ownerView = queries.getRoom(new RoomQuery(owner.id(), roomId));
        assertThat(ownerView.code()).isNull();
        assertThat(ownerView.shared().codeExpiresAt()).isNotNull();
    }

    @Test
    void joinClosesPendingAndRejoinIncrementsEpochAndUsesCurrentSeq() {
        TestUser owner = user("owner");
        TestUser b = user("memberb");
        String roomId = commands.createRoom(owner.id(), "今晚去哪吃");
        String code = codeOf(roomId);

        var applied = commands.applyToRoom(new RoomCommand(b.id(), roomId));
        assertThat(applied).isPresent();
        assertThat(applied.get().status()).isEqualTo(RequestStatusEnum.PENDING);

        commands.joinRoom(b.id(), code);
        assertThat(jdbc.queryForObject("SELECT status FROM join_requests WHERE request_id = ?",
                String.class, applied.get().requestId())).isEqualTo("APPROVED");

        assertThat(commands.leaveRoom(new RoomCommand(b.id(), roomId))).isEqualTo(DepartureEnum.LEFT);
        assertThat(jdbc.queryForObject("SELECT left_at FROM room_members WHERE room_id = ? AND user_id = ?",
                Object.class, roomId, b.id())).isNotNull();
        assertThatThrownBy(() -> queries.getRoom(new RoomQuery(b.id(), roomId)))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.code()).isEqualTo(ErrorCodeEnum.FORBIDDEN));

        jdbc.update("UPDATE rooms SET last_event_seq = 7 WHERE room_id = ?", roomId);
        commands.joinRoom(b.id(), code);
        assertThat(jdbc.queryForObject("""
                SELECT membership_epoch FROM room_members WHERE room_id = ? AND user_id = ?
                """, Long.class, roomId, b.id())).isEqualTo(2);
        assertThat(jdbc.queryForObject("""
                SELECT joined_after_seq FROM room_members WHERE room_id = ? AND user_id = ?
                """, Long.class, roomId, b.id())).isEqualTo(7);
        assertThat(jdbc.queryForObject("""
                SELECT left_at FROM room_members WHERE room_id = ? AND user_id = ?
                """, Object.class, roomId, b.id())).isNull();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM room_members WHERE room_id = ? AND user_id = ?
                """, Integer.class, roomId, b.id())).isEqualTo(1);
    }

    @Test
    void applyReusesPendingAndReviewApproveOrReject() {
        TestUser owner = user("owner");
        TestUser b = user("memberb");
        String roomId = commands.createRoom(owner.id(), "今晚去哪吃");

        ApplicationResult first = commands.applyToRoom(new RoomCommand(b.id(), roomId)).orElseThrow();
        ApplicationResult second = commands.applyToRoom(new RoomCommand(b.id(), roomId)).orElseThrow();
        assertThat(second.requestId()).isEqualTo(first.requestId());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM join_requests WHERE room_id = ?",
                Integer.class, roomId)).isEqualTo(1);

        var pending = queries.listRequests(new RoomQuery(owner.id(), roomId));
        assertThat(pending).hasSize(1);
        assertThat(pending.getFirst().username()).isEqualTo(b.username());
        assertThat(pending.getFirst().requestId()).isEqualTo(first.requestId());

        assertThatThrownBy(() -> queries.listRequests(new RoomQuery(b.id(), roomId)))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.code()).isEqualTo(ErrorCodeEnum.FORBIDDEN));

        ApplicationResult rejected = commands.reviewRequest(new RoomCommand(owner.id(), roomId),
                first.requestId(), ReviewEnum.REJECT);
        assertThat(rejected.status()).isEqualTo(RequestStatusEnum.REJECTED);
        assertThatThrownBy(() -> queries.getRoom(new RoomQuery(b.id(), roomId)))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.code()).isEqualTo(ErrorCodeEnum.FORBIDDEN));

        ApplicationResult reapplied = commands.applyToRoom(new RoomCommand(b.id(), roomId)).orElseThrow();
        assertThat(reapplied.requestId()).isNotEqualTo(first.requestId());
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM join_requests WHERE room_id = ? AND user_id = ? AND status = 'PENDING'
                """, Integer.class, roomId, b.id())).isEqualTo(1);

        ApplicationResult approved = commands.reviewRequest(new RoomCommand(owner.id(), roomId),
                reapplied.requestId(), ReviewEnum.APPROVE);
        assertThat(approved.status()).isEqualTo(RequestStatusEnum.APPROVED);
        assertThat(queries.listRequests(new RoomQuery(owner.id(), roomId))).isEmpty();
        assertThat(queries.getRoom(new RoomQuery(b.id(), roomId)).role().name()).isEqualTo("MEMBER");

        assertThatThrownBy(() -> commands.reviewRequest(new RoomCommand(owner.id(), roomId),
                reapplied.requestId(), ReviewEnum.APPROVE))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.code()).isEqualTo(ErrorCodeEnum.REQUEST_RESOLVED));
    }

    @Test
    void fullRoomKeepsPendingRequestAndManualApprovalAfterLeave() {
        TestUser owner = user("owner");
        String roomId = commands.createRoom(owner.id(), "今晚去哪吃");
        String code = codeOf(roomId);
        for (int i = 0; i < 199; i++) {
            TestUser filler = user("f");
            jdbc.update("INSERT INTO room_members(room_id, user_id, membership_epoch, joined_after_seq) "
                    + "VALUES(?, ?, 1, 0)", roomId, filler.id());
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM room_members WHERE room_id = ? AND left_at IS NULL",
                Integer.class, roomId)).isEqualTo(200);

        TestUser applicant = user("applicant");
        ApplicationResult request = commands.applyToRoom(new RoomCommand(applicant.id(), roomId)).orElseThrow();
        assertThatThrownBy(() -> commands.reviewRequest(new RoomCommand(owner.id(), roomId),
                request.requestId(), ReviewEnum.APPROVE))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.code()).isEqualTo(ErrorCodeEnum.ROOM_FULL));
        assertThat(jdbc.queryForObject("SELECT status FROM join_requests WHERE request_id = ?",
                String.class, request.requestId())).isEqualTo("PENDING");

        TestUser codeJoiner = user("codejoiner");
        assertThatThrownBy(() -> commands.joinRoom(codeJoiner.id(), code))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.code()).isEqualTo(ErrorCodeEnum.ROOM_FULL));
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM join_requests WHERE room_id = ? AND user_id = ? AND status = 'PENDING'
                """, Integer.class, roomId, codeJoiner.id())).isZero();

        jdbc.update("UPDATE room_members SET left_at = UTC_TIMESTAMP(6) WHERE room_id = ? AND user_id IN ("
                + "SELECT user_id FROM (SELECT user_id FROM room_members WHERE room_id = ? AND user_id <> ? LIMIT 1) x)",
                roomId, roomId, owner.id());
        assertThat(commands.reviewRequest(new RoomCommand(owner.id(), roomId),
                request.requestId(), ReviewEnum.APPROVE).status()).isEqualTo(RequestStatusEnum.APPROVED);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM room_members WHERE room_id = ? AND left_at IS NULL",
                Integer.class, roomId)).isEqualTo(200);
    }

    @Test
    void leaveCleansPrivateCopyAndDissolveCleansRoomData() {
        TestUser owner = user("owner");
        TestUser b = user("memberb");
        TestUser pendingUser = user("pending");
        String roomId = commands.createRoom(owner.id(), "今晚去哪吃");
        commands.joinRoom(b.id(), codeOf(roomId));
        String roundId = seedRound(roomId, "今晚去哪吃");
        jdbc.update("""
                INSERT INTO answers(id, round_id, entries_json) VALUES(?, ?, ?)
                """, "a1", roundId, "{}");
        jdbc.update("INSERT INTO ballots(id, round_id, choice) VALUES(?, ?, 'YES')", "b1", roundId);
        jdbc.update("""
                INSERT INTO answer_reuse(room_id, user_id, membership_epoch, source_round_id, ciphertext)
                VALUES(?, ?, 1, ?, ?)
                """, roomId, b.id(), roundId, new byte[]{1});
        jdbc.update("""
                INSERT INTO decision_jobs(job_id, round_id, attempt, status) VALUES('job-1', ?, 1, 'PENDING')
                """, roundId);
        jdbc.update("UPDATE rounds SET active_job_id = 'job-1' WHERE id = ?", roundId);
        commands.applyToRoom(new RoomCommand(pendingUser.id(), roomId));

        assertThat(commands.leaveRoom(new RoomCommand(b.id(), roomId))).isEqualTo(DepartureEnum.LEFT);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM answer_reuse WHERE room_id = ? AND user_id = ?",
                Integer.class, roomId, b.id())).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM answers WHERE id = 'a1'", Integer.class))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ballots WHERE id = 'b1'", Integer.class))
                .isEqualTo(1);

        assertThat(commands.leaveRoom(new RoomCommand(owner.id(), roomId))).isEqualTo(DepartureEnum.DISSOLVED);
        assertThat(jdbc.queryForObject("SELECT dissolved_at FROM rooms WHERE room_id = ?",
                Object.class, roomId)).isNotNull();
        assertThat(codeOf(roomId)).isNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM join_requests WHERE room_id = ?",
                Integer.class, roomId)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM answers", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ballots", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM answer_reuse", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT status FROM decision_jobs WHERE job_id = 'job-1'",
                String.class)).isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject("SELECT active_job_id FROM rounds WHERE id = ?", String.class, roundId))
                .isNull();

        assertThatThrownBy(() -> queries.getRoom(new RoomQuery(owner.id(), roomId)))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.code()).isEqualTo(ErrorCodeEnum.DISSOLVED));
    }

    @Test
    void rosterIsPrivateToMembersAndOnlyOwnerCanRemoveAnotherMember() throws Exception {
        TestUser owner = user("owner");
        TestUser b = user("member");
        TestUser outsider = user("outsider");
        String id = commands.createRoom(owner.id(), "读书会");
        commands.joinRoom(b.id(), codeOf(id));
        String path = "/api/v1/rooms/" + id + "/members";
        mvc.perform(get(path).header("Authorization", bearer(outsider.id()))).andExpect(status().isForbidden());
        mvc.perform(get(path).header("Authorization", bearer(b.id())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].role").value("OWNER"))
                .andExpect(jsonPath("$.items[1].username").value(b.username()))
                .andExpect(jsonPath("$.items[1].user_id").isEmpty())
                .andExpect(jsonPath("$.items[1].submitted").doesNotExist())
                .andExpect(jsonPath("$.items[1].voted").doesNotExist());
        mvc.perform(get(path).header("Authorization", bearer(owner.id())))
                .andExpect(jsonPath("$.items[1].user_id").value(b.id()));
        mvc.perform(delete(path + "/" + owner.id()).header("Authorization", bearer(b.id())))
                .andExpect(status().isForbidden());
        mvc.perform(delete(path + "/" + owner.id()).header("Authorization", bearer(owner.id())))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(delete(path + "/" + b.id()).header("Authorization", bearer(owner.id())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.member_count").value(1));
        mvc.perform(get(path).header("Authorization", bearer(b.id()))).andExpect(status().isForbidden());
        assertThat(queries.myRooms(b.id()).rooms()).isEmpty();
    }

    @Test
    void independentNoticeWorksBeforeFirstRoundAndOnlyEmitsChanges() throws Exception {
        TestUser owner = user("owner");
        TestUser member = user("member");
        String id = commands.createRoom(owner.id(), "晚餐");
        commands.joinRoom(member.id(), codeOf(id));
        String url = "/api/v1/rooms/" + id + "/notice";
        String body = json.writeValueAsString(java.util.Map.of("notice", " 周五集合 "));
        mvc.perform(patch(url).header("Authorization", bearer(member.id()))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        for (int i = 0; i < 2; i++) {
            mvc.perform(patch(url).header("Authorization", bearer(owner.id()))
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.notice").value("周五集合"))
                    .andExpect(jsonPath("$.last_event_seq").value(1));
        }
        var query = new RoomQuery(member.id(), id);
        assertThat(queries.listEvents(query, 0).items()).singleElement().satisfies(event -> {
            assertThat(event.roundId()).isNull();
            assertThat(event.text()).isEqualTo("群主设置了公告：周五集合");
        });
        mvc.perform(patch(url).header("Authorization", bearer(owner.id()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(java.util.Map.of("notice", "字".repeat(501)))))
                .andExpect(status().isUnprocessableEntity());
        commands.updateNotice(new RoomCommand(owner.id(), id), "");
        assertThat(queries.getRoom(query).notice()).isEmpty();
        assertThat(queries.listEvents(query, 1).items().getFirst().text()).isEqualTo("群主已清空公告");
    }

    @Test
    void myRoomsListsActiveRoomsAndLatestApplicationPerRoom() {
        TestUser owner = user("owner");
        TestUser b = user("memberb");
        String owned = commands.createRoom(owner.id(), "周末去哪玩");
        String joined = commands.createRoom(b.id(), "今晚去哪吃");
        commands.joinRoom(owner.id(), codeOf(joined));
        String rejectedRoom = commands.createRoom(b.id(), "读书会");
        ApplicationResult rejected = commands.applyToRoom(new RoomCommand(owner.id(), rejectedRoom)).orElseThrow();
        commands.reviewRequest(new RoomCommand(b.id(), rejectedRoom), rejected.requestId(), ReviewEnum.REJECT);

        DirectoryView directory = queries.myRooms(owner.id());
        assertThat(directory.rooms()).extracting(DirectoryView.Room::roomId)
                .containsExactlyInAnyOrder(owned, joined);
        assertThat(directory.rooms()).anySatisfy(room -> {
            if (room.roomId().equals(owned)) {
                assertThat(room.role().name()).isEqualTo("OWNER");
                assertThat(room.phase()).isNull();
            }
        });
        assertThat(directory.applications()).singleElement().satisfies(app -> {
            assertThat(app.roomId()).isEqualTo(rejectedRoom);
            assertThat(app.status()).isEqualTo(RequestStatusEnum.REJECTED);
        });
    }

    @Test
    void directoryReportsCreationAndLastMessageForOwnerAndMember() throws Exception {
        TestUser owner = user("owner");
        TestUser member = user("member");
        String roomId = commands.createRoom(owner.id(), "周末去哪玩");
        commands.joinRoom(member.id(), codeOf(roomId));
        DirectoryView.Room initial = queries.myRooms(member.id()).rooms().getFirst();
        assertThat(initial.createdAt()).isNotNull();
        assertThat(initial.lastMessageAt()).isNull();

        String round = seedRound(roomId, "周末去哪玩");
        jdbc.update("""
                INSERT INTO room_events(room_id, seq, round_id, kind, created_at, text)
                VALUES (?, 1, ?, 'PROMPT', '2026-12-23 01:10:00', '室内活动'),
                       (?, 2, ?, 'PUBLISHED', '2026-12-23 01:11:00', '已公示')
                """, roomId, round, roomId, round);
        jdbc.update("UPDATE rooms SET last_event_seq = 1 WHERE room_id = ?", roomId);
        assertThat(queries.myRooms(owner.id()).rooms().getFirst().lastMessageAt())
                .isEqualTo(Instant.parse("2026-12-23T01:10:00Z"));
        jdbc.update("UPDATE rooms SET last_event_seq = 2 WHERE room_id = ?", roomId);
        mvc.perform(get("/api/v1/rooms").header("Authorization", bearer(member.id())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rooms[0].role").value("MEMBER"))
                .andExpect(jsonPath("$.rooms[0].created_at").value(initial.createdAt().toString()))
                .andExpect(jsonPath("$.rooms[0].last_message_at").value("2026-12-23T01:11:00Z"));
    }

    @Test
    void httpFlowReturnsContractShapesAndErrors() throws Exception {
        TestUser owner = user("owner");
        TestUser member = user("member");

        var create = mvc.perform(post("/api/v1/rooms")
                        .header("Authorization", bearer(owner.id()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"goal\":\"  今晚去哪吃  \"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.room_id").isNotEmpty())
                .andExpect(jsonPath("$.goal").value("今晚去哪吃"))
                .andExpect(jsonPath("$.role").value("OWNER"))
                .andExpect(jsonPath("$.member_count").value(1))
                .andExpect(jsonPath("$.current").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(content().string(not(containsString("\"current\":{}"))))
                .andReturn();
        String roomId = json.readTree(create.getResponse().getContentAsString()).get("room_id").asText();
        String code = codeOf(roomId);

        mvc.perform(get("/api/v1/rooms/" + roomId).header("Authorization", bearer(member.id())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mvc.perform(post("/api/v1/rooms/join")
                        .header("Authorization", bearer(member.id()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("MEMBER"))
                .andExpect(jsonPath("$.member_count").value(2));

        mvc.perform(get("/api/v1/rooms").header("Authorization", bearer(member.id())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rooms[0].room_id").value(roomId))
                .andExpect(jsonPath("$.rooms[0].role").value("MEMBER"));

        mvc.perform(patch("/api/v1/rooms/" + roomId)
                        .header("Authorization", bearer(member.id()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"goal\":\"新目标\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mvc.perform(post("/api/v1/rooms").header("Authorization", bearer(owner.id()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"goal\":\"  \"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.field").value("goal"));

        mvc.perform(post("/api/v1/rooms/join").header("Authorization", bearer(owner.id()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"123\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.field").value("code"));
    }

    @Test
    void concurrentJoinAndApprovalGrantOnlyOneLastSlot() throws Exception {
        TestUser owner = user("owner");
        String roomId = commands.createRoom(owner.id(), "今晚去哪吃");
        for (int i = 0; i < 198; i++) {
            TestUser filler = user("f");
            jdbc.update("INSERT INTO room_members(room_id, user_id, membership_epoch, joined_after_seq) "
                    + "VALUES(?, ?, 1, 0)", roomId, filler.id());
        }
        TestUser applicant = user("applicant");
        ApplicationResult pending = commands.applyToRoom(new RoomCommand(applicant.id(), roomId)).orElseThrow();
        TestUser codeJoiner = user("codejoiner");
        String code = codeOf(roomId);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM room_members WHERE room_id = ? AND left_at IS NULL",
                Integer.class, roomId)).isEqualTo(199);

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Object> approve = pool.submit(() -> {
                start.await();
                try {
                    return commands.reviewRequest(new RoomCommand(owner.id(), roomId),
                            pending.requestId(), ReviewEnum.APPROVE);
                } catch (Exception error) {
                    return error;
                }
            });
            Future<Object> join = pool.submit(() -> {
                start.await();
                try {
                    return commands.joinRoom(codeJoiner.id(), code);
                } catch (Exception error) {
                    return error;
                }
            });
            start.countDown();
            Object approveResult = approve.get();
            Object joinResult = join.get();
            long successCount = List.of(approveResult, joinResult).stream()
                    .filter(result -> !(result instanceof Exception)).count();
            assertThat(successCount).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM room_members WHERE room_id = ? AND left_at IS NULL",
                    Integer.class, roomId)).isEqualTo(200);
            Object failure = approveResult instanceof Exception ? approveResult : joinResult;
            assertThat(failure).isInstanceOfSatisfying(BusinessException.class,
                    error -> assertThat(error.code()).isEqualTo(ErrorCodeEnum.ROOM_FULL));
        } finally {
            pool.shutdownNow();
        }
    }
}
