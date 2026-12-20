package com.howtosay.business;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.howtosay.business.common.error.BusinessException;
import com.howtosay.business.common.error.ErrorCodeEnum;
import com.howtosay.business.infrastructure.security.SessionTokens;
import com.howtosay.business.modules.room.app.cmd.RoomCommandService;
import com.howtosay.business.modules.room.app.query.RoomQueryService;
import com.howtosay.business.modules.room.domain.entity.RoomEvent;
import com.howtosay.business.modules.room.domain.repository.RoomEventRepository;
import com.howtosay.business.modules.room.domain.repository.RoomRepository;
import com.howtosay.business.modules.room.dto.cmd.RoomCommand;
import com.howtosay.business.modules.room.dto.query.RoomQuery;
import com.howtosay.business.modules.room.dto.view.DirectoryView;
import com.howtosay.business.modules.room.dto.view.FeedView;
import com.howtosay.business.modules.room.dto.view.RoomView;
import com.howtosay.business.modules.room.enums.EventKindEnum;
import com.howtosay.business.modules.round.enums.PhaseEnum;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/hts_business_test?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true",
        "spring.flyway.enabled=true",
        "agent.mode=stub",
        "JWT_SECRET=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "ANSWER_REUSE_KEY=BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB="
})
@AutoConfigureMockMvc
class RoomSnapshotIntegrationTest {
    private static final String CONFIG_JSON =
            "{\"prompt\":\"注意\",\"notice\":\"公告\",\"sections\":[{\"key\":\"want\",\"title\":\"想要的\"}],\"collect_seconds\":300}";
    private static final String PROPOSAL_JSON =
            "{\"title\":\"方案\",\"action\":\"行动\",\"reasons\":[\"理由\"],"
            + "\"evidence\":[{\"source\":\"group\",\"fact\":\"事实\",\"observed_at\":\"2026-12-19T10:00:00Z\"}],"
            + "\"warnings\":[],\"mode\":\"LIVE\",\"conflicts\":[]}";
    private static final String TALLY_JSON = "{\"yes\":2,\"no\":1,\"missed\":1,\"passed\":true}";

    @Autowired JdbcTemplate jdbc;
    @Autowired RoomCommandService commands;
    @Autowired RoomQueryService queries;
    @Autowired RoomEventRepository eventRepository;
    @Autowired RoomRepository roomRepository;
    @Autowired PlatformTransactionManager txManager;
    @Autowired StringRedisTemplate redis;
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

    private void addMember(String roomId, String userId, long epoch, long joinedAfter) {
        jdbc.update("INSERT INTO room_members(room_id, user_id, membership_epoch, joined_after_seq) "
                + "VALUES(?, ?, ?, ?)", roomId, userId, epoch, joinedAfter);
    }

    private String seedRound(String roomId, String phase, Instant deadline) {
        String roundId = "r-" + UUID.randomUUID();
        LocalDateTime deadlineDb = deadline == null ? null : LocalDateTime.ofInstant(deadline, ZoneOffset.UTC);
        jdbc.update("""
                INSERT INTO rounds(id, room_id, number, phase, goal, config_json, prompt_rev, notice_rev,
                                   eligible_count, deadline_at, proposal_json, tally_json, failure, can_retry)
                VALUES(?, ?, 1, ?, '本轮目标', ?, 1, 2, 3, ?, ?, ?, 'TIMEOUT', TRUE)
                """, roundId, roomId, phase, CONFIG_JSON, deadlineDb, PROPOSAL_JSON, TALLY_JSON);
        jdbc.update("UPDATE rooms SET current_round_id = ? WHERE room_id = ?", roundId, roomId);
        return roundId;
    }

    private void addRoundMember(String roundId, String userId, long epoch, boolean submitted, boolean voted) {
        jdbc.update("""
                INSERT INTO round_members(round_id, user_id, membership_epoch, submitted, voted)
                VALUES(?, ?, ?, ?, ?)
                """, roundId, userId, epoch, submitted, voted);
    }

    private void addEvent(String roomId, String roundId, long seq, String kind, String text,
                          String proposalJson, String tallyJson) {
        jdbc.update("""
                INSERT INTO room_events(room_id, seq, round_id, kind, created_at, text, proposal_json, tally_json)
                VALUES(?, ?, ?, ?, UTC_TIMESTAMP(6), ?, ?, ?)
                """, roomId, seq, roundId, kind, text, proposalJson, tallyJson);
    }

    private String bearer(String userId) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        return "Bearer " + tokens.issue(userId, now, now.plus(1, ChronoUnit.HOURS));
    }

    @Test
    void collectingSnapshotUsesCacheAndPersonalReceipts() {
        TestUser owner = user("owner");
        TestUser member = user("member");
        String roomId = commands.createRoom(owner.id(), "今晚去哪吃");
        addMember(roomId, member.id(), 1, 0);
        String roundId = seedRound(roomId, "COLLECTING", Instant.now().plus(300, ChronoUnit.SECONDS));
        addRoundMember(roundId, owner.id(), 1, true, false);
        addRoundMember(roundId, member.id(), 1, false, true);

        RoomView ownerView = queries.getRoom(new RoomQuery(owner.id(), roomId));
        RoomView memberView = queries.getRoom(new RoomQuery(member.id(), roomId));

        assertThat(ownerView.role().name()).isEqualTo("OWNER");
        assertThat(memberView.role().name()).isEqualTo("MEMBER");
        assertThat(ownerView.eligible()).isTrue();
        assertThat(ownerView.submitted()).isTrue();
        assertThat(ownerView.voted()).isFalse();
        assertThat(memberView.eligible()).isTrue();
        assertThat(memberView.submitted()).isFalse();
        assertThat(memberView.voted()).isTrue();

        assertThat(ownerView.shared()).isEqualTo(memberView.shared());
        RoomView.Round current = ownerView.shared().current();
        assertThat(current).isNotNull();
        assertThat(current.phase()).isEqualTo(PhaseEnum.COLLECTING);
        assertThat(current.goal()).isEqualTo("本轮目标");
        assertThat(current.prompt()).isEqualTo("注意");
        assertThat(current.notice()).isEqualTo("公告");
        assertThat(current.questionnaire().sections()).singleElement().satisfies(section -> {
            assertThat(section.key()).isEqualTo("want");
            assertThat(section.title()).isEqualTo("想要的");
        });
        assertThat(current.collectSeconds()).isEqualTo(300);
        assertThat(current.promptRev()).isEqualTo(1);
        assertThat(current.noticeRev()).isEqualTo(2);
        assertThat(current.eligibleCount()).isEqualTo(3);
        assertThat(current.deadlineAt()).isNotNull();
        assertThat(current.proposal()).isNull();
        assertThat(current.tally()).isNull();
        assertThat(current.failure()).isNull();
        assertThat(current.canRetry()).isFalse();

        String cacheKey = "hts:room:" + roomId + ":" + ownerView.shared().revision();
        assertThat(redis.hasKey(cacheKey)).isTrue();
        assertThat(redis.getExpire(cacheKey)).isPositive();
    }

    @Test
    void phaseVisibilityAndMembershipEpochEligibility() {
        TestUser owner = user("owner");
        for (PhaseEnum phase : PhaseEnum.values()) {
            String roomId = commands.createRoom(owner.id(), "目标-" + phase);
            String roundId = seedRound(roomId, phase.name(), Instant.now().plus(60, ChronoUnit.SECONDS));
            addRoundMember(roundId, owner.id(), 1, true, true);

            RoomView view = queries.getRoom(new RoomQuery(owner.id(), roomId));
            RoomView.Round current = view.shared().current();
            assertThat(current.phase()).isEqualTo(phase);
            assertThat(current.deadlineAt() == null)
                    .isEqualTo(!(phase == PhaseEnum.COLLECTING || phase == PhaseEnum.VOTING));
            assertThat(current.proposal() == null)
                    .isEqualTo(!(phase == PhaseEnum.PUBLISHED || phase == PhaseEnum.VOTING || phase == PhaseEnum.CLOSED));
            assertThat(current.tally() == null).isEqualTo(phase != PhaseEnum.CLOSED);
            assertThat(current.failure() == null).isEqualTo(phase != PhaseEnum.FAILED);
            assertThat(current.canRetry()).isEqualTo(phase == PhaseEnum.FAILED);

            DirectoryView directory = queries.myRooms(owner.id());
            assertThat(directory.rooms()).anySatisfy(room -> {
                if (room.roomId().equals(roomId)) assertThat(room.phase()).isEqualTo(phase);
            });
        }

        // membership_epoch mismatch -> ineligible, receipts hidden
        String roomId = commands.createRoom(owner.id(), "资格校验");
        String roundId = seedRound(roomId, "COLLECTING", Instant.now().plus(60, ChronoUnit.SECONDS));
        addRoundMember(roundId, owner.id(), 2, true, true);
        RoomView ineligible = queries.getRoom(new RoomQuery(owner.id(), roomId));
        assertThat(ineligible.eligible()).isFalse();
        assertThat(ineligible.submitted()).isFalse();
        assertThat(ineligible.voted()).isFalse();

        jdbc.update("UPDATE round_members SET membership_epoch = 1 WHERE round_id = ? AND user_id = ?",
                roundId, owner.id());
        RoomView eligible = queries.getRoom(new RoomQuery(owner.id(), roomId));
        assertThat(eligible.eligible()).isTrue();
        assertThat(eligible.submitted()).isTrue();
        assertThat(eligible.voted()).isTrue();
    }

    @Test
    void leavingMemberCannotUseStaleCache() {
        TestUser owner = user("owner");
        TestUser member = user("member");
        String roomId = commands.createRoom(owner.id(), "缓存权限");
        addMember(roomId, member.id(), 1, 0);
        String roundId = seedRound(roomId, "COLLECTING", Instant.now().plus(60, ChronoUnit.SECONDS));
        addRoundMember(roundId, member.id(), 1, false, false);
        RoomView cached = queries.getRoom(new RoomQuery(member.id(), roomId));
        String oldKey = "hts:room:" + roomId + ":" + cached.shared().revision();
        assertThat(redis.hasKey(oldKey)).isTrue();

        commands.leaveRoom(new RoomCommand(member.id(), roomId));

        assertThatThrownBy(() -> queries.getRoom(new RoomQuery(member.id(), roomId)))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.code()).isEqualTo(ErrorCodeEnum.FORBIDDEN));
    }

    @Test
    void listEventsPagesAndFiltersByJoinedAfterSeq() {
        TestUser owner = user("owner");
        TestUser member = user("member");
        String roomId = commands.createRoom(owner.id(), "事件分页");
        String roundId = seedRound(roomId, "COLLECTING", Instant.now().plus(60, ChronoUnit.SECONDS));
        for (int seq = 1; seq <= 55; seq++) {
            addEvent(roomId, roundId, seq, "COLLECTING", "事件" + seq,
                    seq == 2 ? PROPOSAL_JSON : null, seq == 3 ? TALLY_JSON : null);
        }

        FeedView first = queries.listEvents(new RoomQuery(owner.id(), roomId), 0);
        assertThat(first.items()).hasSize(50);
        assertThat(first.hasMore()).isTrue();
        assertThat(first.nextAfter()).isEqualTo(50);
        assertThat(first.items().getFirst().seq()).isEqualTo(1);
        assertThat(first.items().getLast().seq()).isEqualTo(50);
        assertThat(first.items().get(1).proposal()).isNotNull();
        assertThat(first.items().get(2).tally().yes()).isEqualTo(2);

        FeedView second = queries.listEvents(new RoomQuery(owner.id(), roomId), 50);
        assertThat(second.items()).hasSize(5);
        assertThat(second.hasMore()).isFalse();
        assertThat(second.nextAfter()).isEqualTo(55);
        assertThat(second.items().getFirst().seq()).isEqualTo(51);
        assertThat(second.items().getLast().seq()).isEqualTo(55);

        addMember(roomId, member.id(), 1, 30);
        FeedView memberView = queries.listEvents(new RoomQuery(member.id(), roomId), 0);
        assertThat(memberView.items()).hasSize(25);
        assertThat(memberView.hasMore()).isFalse();
        assertThat(memberView.nextAfter()).isEqualTo(55);
        assertThat(memberView.items().getFirst().seq()).isEqualTo(31);

        FeedView after40 = queries.listEvents(new RoomQuery(member.id(), roomId), 40);
        assertThat(after40.items()).hasSize(15);
        assertThat(after40.items().getFirst().seq()).isEqualTo(41);

        FeedView empty = queries.listEvents(new RoomQuery(member.id(), roomId), 55);
        assertThat(empty.items()).isEmpty();
        assertThat(empty.hasMore()).isFalse();
        assertThat(empty.nextAfter()).isEqualTo(55);
    }

    @Test
    void eventWriterAllocatesSequenceInsideTransactionAndRollsBack() {
        TestUser owner = user("owner");
        String roomId = commands.createRoom(owner.id(), "事件写入");
        String roundId = seedRound(roomId, "COLLECTING", Instant.now().plus(60, ChronoUnit.SECONDS));
        TransactionTemplate tx = new TransactionTemplate(txManager);

        Long first = tx.execute(status -> {
            roomRepository.lockById(roomId).orElseThrow();
            long seq = eventRepository.nextSequence(roomId);
            eventRepository.insert(roomId, new RoomEvent(seq, roundId, EventKindEnum.COLLECTING,
                    Instant.parse("2026-12-19T10:00:00Z"), "第一条", null, null));
            return seq;
        });
        Long second = tx.execute(status -> {
            roomRepository.lockById(roomId).orElseThrow();
            long seq = eventRepository.nextSequence(roomId);
            eventRepository.insert(roomId, new RoomEvent(seq, roundId, EventKindEnum.COLLECTING,
                    Instant.parse("2026-12-19T10:00:01Z"), "第二条", null, null));
            return seq;
        });
        assertThat(first).isEqualTo(1L);
        assertThat(second).isEqualTo(2L);
        assertThat(jdbc.queryForObject("SELECT last_event_seq FROM rooms WHERE room_id = ?", Long.class, roomId))
                .isEqualTo(2L);
        assertThat(queries.listEvents(new RoomQuery(owner.id(), roomId), 0).items()).hasSize(2);

        assertThatThrownBy(() -> tx.execute(status -> {
            roomRepository.lockById(roomId).orElseThrow();
            eventRepository.nextSequence(roomId);
            throw new IllegalStateException("rollback");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("SELECT last_event_seq FROM rooms WHERE room_id = ?", Long.class, roomId))
                .isEqualTo(2L);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM room_events WHERE room_id = ?", Integer.class, roomId))
                .isEqualTo(2);
    }

    @Test
    void httpGetRoomReturnsFullRoundSnapshot() throws Exception {
        TestUser owner = user("owner");
        String roomId = commands.createRoom(owner.id(), "HTTP 快照");
        String roundId = seedRound(roomId, "COLLECTING", Instant.now().plus(60, ChronoUnit.SECONDS));
        addRoundMember(roundId, owner.id(), 1, true, false);

        mvc.perform(get("/api/v1/rooms/" + roomId).header("Authorization", bearer(owner.id())))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.current.phase").value("COLLECTING"))
                .andExpect(jsonPath("$.current.goal").value("本轮目标"))
                .andExpect(jsonPath("$.current.config.prompt").value("注意"))
                .andExpect(jsonPath("$.current.config.notice").value("公告"))
                .andExpect(jsonPath("$.current.config.collect_seconds").value(300))
                .andExpect(jsonPath("$.current.eligible").value(true))
                .andExpect(jsonPath("$.current.submitted").value(true))
                .andExpect(jsonPath("$.current.voted").value(false))
                .andExpect(jsonPath("$.current.proposal").value(org.hamcrest.Matchers.nullValue()));
    }
}
