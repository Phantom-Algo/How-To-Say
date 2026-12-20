package com.howtosay.business;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.howtosay.business.common.error.BusinessException;
import com.howtosay.business.common.error.ErrorCodeEnum;
import com.howtosay.business.infrastructure.security.SessionTokens;
import com.howtosay.business.modules.room.app.cmd.RoomCommandService;
import com.howtosay.business.modules.room.app.query.RoomQueryService;
import com.howtosay.business.modules.room.dto.query.RoomQuery;
import com.howtosay.business.modules.room.dto.view.RoomView;
import com.howtosay.business.modules.round.app.cmd.RoundCommandService;
import com.howtosay.business.modules.round.assembler.RoundCommandAssembler;
import com.howtosay.business.modules.round.domain.value.Tally;
import com.howtosay.business.modules.round.dto.cmd.RoundCommand;
import com.howtosay.business.modules.round.dto.req.StartRoundRequest;
import com.howtosay.business.modules.round.enums.ChoiceEnum;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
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
class VotingIntegrationTest {
    private static final String PROPOSAL_JSON =
            "{\"title\":\"方案\",\"action\":\"行动\",\"reasons\":[\"理由\"],"
            + "\"evidence\":[{\"source\":\"group\",\"fact\":\"事实\",\"observed_at\":\"2026-12-19T10:00:00Z\"}],"
            + "\"warnings\":[],\"mode\":\"LIVE\",\"conflicts\":[]}";

    @Autowired JdbcTemplate jdbc;
    @Autowired RoomCommandService roomCommands;
    @Autowired RoomQueryService roomQueries;
    @Autowired RoundCommandService roundCommands;
    @Autowired ObjectMapper json;
    @Autowired SessionTokens tokens;
    @Autowired MockMvc mvc;

    record TestUser(String id, String username) {}
    record Published(String roomId, String roundId, List<TestUser> users) {}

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

    private Published publishNewRound(int memberCount) {
        TestUser owner = user("owner");
        String roomId = roomCommands.createRoom(owner.id(), "今晚去哪吃");
        List<TestUser> users = new ArrayList<>();
        users.add(owner);
        for (int i = 1; i < memberCount; i++) {
            TestUser member = user("member" + i);
            users.add(member);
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
        jdbc.update("UPDATE rounds SET phase = 'PUBLISHED', proposal_json = ? WHERE id = ?", PROPOSAL_JSON, roundId);
        return new Published(roomId, roundId, users);
    }

    private void cast(Published p, TestUser user, ChoiceEnum choice) {
        roundCommands.castVote(new RoundCommand(user.id(), p.roomId(), p.roundId()), choice);
    }

    private void assertBusiness(Runnable action, ErrorCodeEnum code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.code()).isEqualTo(code));
    }

    @Test
    void startVoteRequiresOwnerPublishedProposalAndStartsNewWindow() {
        Published p = publishNewRound(4);
        long revisionBefore = jdbc.queryForObject("SELECT revision FROM rooms WHERE room_id = ?", Integer.class, p.roomId());
        int eventSeqBefore = jdbc.queryForObject("SELECT last_event_seq FROM rooms WHERE room_id = ?", Long.class, p.roomId()).intValue();
        TestUser owner = p.users().getFirst();

        roundCommands.startVote(new RoundCommand(owner.id(), p.roomId(), p.roundId()), 60);

        assertThat(jdbc.queryForObject("SELECT phase FROM rounds WHERE id = ?", String.class, p.roundId()))
                .isEqualTo("VOTING");
        assertThat(jdbc.queryForObject(
                "SELECT TIMESTAMPDIFF(MICROSECOND, UTC_TIMESTAMP(6), deadline_at) FROM rounds WHERE id = ?",
                Long.class, p.roundId())).isBetween(58_000_000L, 60_000_000L);
        assertThat(jdbc.queryForObject("SELECT revision FROM rooms WHERE room_id = ?", Integer.class, p.roomId()))
                .isEqualTo((int) revisionBefore + 1);
        assertThat(jdbc.queryForObject("SELECT kind FROM room_events WHERE room_id = ? AND seq = ?",
                String.class, p.roomId(), eventSeqBefore + 1)).isEqualTo("VOTING");
        assertThat(jdbc.queryForObject("SELECT text FROM room_events WHERE room_id = ? AND seq = ?",
                String.class, p.roomId(), eventSeqBefore + 1)).isEqualTo("群主发起了表决");
        assertThat(jdbc.queryForObject("SELECT proposal_json FROM rounds WHERE id = ?", String.class, p.roundId()))
                .contains("方案");

        TestUser member = p.users().get(1);
        assertBusiness(() -> roundCommands.startVote(new RoundCommand(member.id(), p.roomId(), p.roundId()), 60),
                ErrorCodeEnum.FORBIDDEN);
        assertBusiness(() -> roundCommands.startVote(new RoundCommand(owner.id(), p.roomId(), p.roundId()), 60),
                ErrorCodeEnum.BAD_PHASE);

        Published noProposal = publishNewRound(4);
        jdbc.update("UPDATE rounds SET proposal_json = NULL WHERE id = ?", noProposal.roundId());
        assertBusiness(() -> roundCommands.startVote(
                new RoundCommand(noProposal.users().getFirst().id(), noProposal.roomId(), noProposal.roundId()), 60),
                ErrorCodeEnum.BAD_PHASE);

        Published badSeconds = publishNewRound(4);
        assertBusiness(() -> roundCommands.startVote(
                new RoundCommand(badSeconds.users().getFirst().id(), badSeconds.roomId(), badSeconds.roundId()), 20),
                ErrorCodeEnum.INVALID_INPUT);
    }

    @Test
    void castVoteAllowsUnsubmittedOnceAndKeepsBallotsAnonymous() {
        Published p = publishNewRound(4);
        TestUser owner = p.users().getFirst();
        TestUser b = p.users().get(1);
        TestUser c = p.users().get(2);
        int revisionBefore = jdbc.queryForObject("SELECT revision FROM rooms WHERE room_id = ?", Integer.class, p.roomId());
        int eventSeqBefore = jdbc.queryForObject("SELECT last_event_seq FROM rooms WHERE room_id = ?", Long.class, p.roomId()).intValue();
        roundCommands.startVote(new RoundCommand(owner.id(), p.roomId(), p.roundId()), 60);
        int revisionAfterStart = jdbc.queryForObject("SELECT revision FROM rooms WHERE room_id = ?", Integer.class, p.roomId());

        cast(p, b, ChoiceEnum.YES);

        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM round_members WHERE round_id = ? AND user_id = ? AND voted = TRUE AND submitted = FALSE
                """, Integer.class, p.roundId(), b.id())).isEqualTo(1);
        assertThat(jdbc.queryForMap("SELECT * FROM ballots WHERE round_id = ?", p.roundId()))
                .containsOnlyKeys("id", "round_id", "choice");
        RoomView bView = roomQueries.getRoom(new RoomQuery(b.id(), p.roomId()));
        assertThat(bView.voted()).isTrue();
        assertThat(bView.submitted()).isFalse();
        assertThat(roomQueries.getRoom(new RoomQuery(owner.id(), p.roomId())).voted()).isFalse();
        assertThat(jdbc.queryForObject("SELECT revision FROM rooms WHERE room_id = ?", Integer.class, p.roomId()))
                .isEqualTo(revisionAfterStart);
        assertThat(jdbc.queryForObject("SELECT last_event_seq FROM rooms WHERE room_id = ?", Long.class, p.roomId()))
                .isEqualTo(eventSeqBefore + 1L);

        assertBusiness(() -> cast(p, b, ChoiceEnum.YES), ErrorCodeEnum.ALREADY_VOTED);
        assertBusiness(() -> cast(p, b, ChoiceEnum.NO), ErrorCodeEnum.ALREADY_VOTED);
        cast(p, c, ChoiceEnum.NO);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ballots WHERE round_id = ?", Integer.class, p.roundId()))
                .isEqualTo(2);

        TestUser mid = user("mid");
        jdbc.update("INSERT INTO room_members(room_id, user_id, membership_epoch, joined_after_seq) "
                + "VALUES(?, ?, 1, 0)", p.roomId(), mid.id());
        assertBusiness(() -> cast(p, mid, ChoiceEnum.YES), ErrorCodeEnum.NOT_ELIGIBLE);

        TestUser outsider = user("outsider");
        assertBusiness(() -> cast(p, outsider, ChoiceEnum.YES), ErrorCodeEnum.FORBIDDEN);
        assertBusiness(() -> roundCommands.castVote(
                new RoundCommand(b.id(), p.roomId(), "old-round"), ChoiceEnum.YES), ErrorCodeEnum.STALE_ROUND);
    }

    @Test
    void tallyCombinationsUseFrozenEligibleCountAndClearBallots() throws Exception {
        int[][] cases = {{2, 1}, {1, 2}, {1, 1}, {0, 0}, {1, 0}};
        for (int[] tallyCase : cases) {
            Published p = publishNewRound(4);
            TestUser owner = p.users().getFirst();
            roundCommands.startVote(new RoundCommand(owner.id(), p.roomId(), p.roundId()), 60);
            int yes = tallyCase[0];
            int no = tallyCase[1];
            for (int i = 0; i < yes; i++) cast(p, p.users().get(i), ChoiceEnum.YES);
            for (int i = 0; i < no; i++) cast(p, p.users().get(yes + i), ChoiceEnum.NO);

            roundCommands.endVote(new RoundCommand(owner.id(), p.roomId(), p.roundId()));

            assertThat(jdbc.queryForObject("SELECT phase FROM rounds WHERE id = ?", String.class, p.roundId()))
                    .isEqualTo("CLOSED");
            assertThat(jdbc.queryForObject("SELECT closed_at FROM rounds WHERE id = ?", Object.class, p.roundId()))
                    .isNotNull();
            String tallyJson = jdbc.queryForObject("SELECT tally_json FROM rounds WHERE id = ?",
                    String.class, p.roundId());
            Tally expected = Tally.settle(4, yes, no);
            assertThat(json.readValue(tallyJson, Tally.class)).isEqualTo(expected);
            assertThat(expected.passed()).isEqualTo(yes > no);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ballots WHERE round_id = ?",
                    Integer.class, p.roundId())).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM round_members WHERE round_id = ? AND voted = TRUE",
                    Integer.class, p.roundId())).isEqualTo(yes + no);
            assertThat(jdbc.queryForObject("SELECT kind FROM room_events WHERE room_id = ? AND round_id = ? "
                    + "AND kind = 'CLOSED'", String.class, p.roomId(), p.roundId())).isEqualTo("CLOSED");
            assertThat(jdbc.queryForObject("SELECT tally_json FROM room_events WHERE room_id = ? AND round_id = ? "
                    + "AND kind = 'CLOSED'", String.class, p.roomId(), p.roundId())).isEqualTo(tallyJson);

            RoomView view = roomQueries.getRoom(new RoomQuery(owner.id(), p.roomId()));
            assertThat(view.shared().current().phase().name()).isEqualTo("CLOSED");
            assertThat(view.shared().current().tally()).isEqualTo(expected);
            assertThat(view.shared().current().deadlineAt()).isNull();

            assertBusiness(() -> roundCommands.endVote(new RoundCommand(owner.id(), p.roomId(), p.roundId())),
                    ErrorCodeEnum.BAD_PHASE);
            assertBusiness(() -> roundCommands.startVote(new RoundCommand(owner.id(), p.roomId(), p.roundId()), 60),
                    ErrorCodeEnum.BAD_PHASE);

            TestUser newcomer = user("newcomer");
            jdbc.update("INSERT INTO room_members(room_id, user_id, membership_epoch, joined_after_seq) "
                    + "VALUES(?, ?, 1, 0)", p.roomId(), newcomer.id());
            jdbc.update("UPDATE rooms SET revision = revision + 1 WHERE room_id = ?", p.roomId());
            RoomView afterJoin = roomQueries.getRoom(new RoomQuery(owner.id(), p.roomId()));
            assertThat(afterJoin.shared().memberCount()).isEqualTo(5);
            assertThat(afterJoin.shared().current().tally().missed()).isEqualTo(4 - yes - no);
        }
    }

    @Test
    void deadlineSettlesFirstThenRejectsAndCloseIfDueSettlesOnce() throws Exception {
        Published p = publishNewRound(4);
        TestUser owner = p.users().getFirst();
        TestUser b = p.users().get(1);
        roundCommands.startVote(new RoundCommand(owner.id(), p.roomId(), p.roundId()), 60);
        jdbc.update("UPDATE rounds SET deadline_at = UTC_TIMESTAMP(6) WHERE id = ?", p.roundId());

        assertBusiness(() -> cast(p, b, ChoiceEnum.YES), ErrorCodeEnum.DEADLINE_PASSED);
        assertThat(jdbc.queryForObject("SELECT phase FROM rounds WHERE id = ?", String.class, p.roundId()))
                .isEqualTo("CLOSED");
        assertThat(json.readValue(jdbc.queryForObject("SELECT tally_json FROM rounds WHERE id = ?",
                String.class, p.roundId()), Tally.class)).isEqualTo(Tally.settle(4, 0, 0));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM round_members WHERE round_id = ? AND user_id = ? AND voted = TRUE",
                Integer.class, p.roundId(), b.id())).isZero();
        assertBusiness(() -> cast(p, b, ChoiceEnum.YES), ErrorCodeEnum.BAD_PHASE);

        Published p2 = publishNewRound(4);
        TestUser owner2 = p2.users().getFirst();
        roundCommands.startVote(new RoundCommand(owner2.id(), p2.roomId(), p2.roundId()), 60);
        roundCommands.closeIfDue(p2.roomId(), p2.roundId());
        assertThat(jdbc.queryForObject("SELECT phase FROM rounds WHERE id = ?", String.class, p2.roundId()))
                .isEqualTo("VOTING");
        cast(p2, p2.users().get(1), ChoiceEnum.YES);
        cast(p2, p2.users().get(2), ChoiceEnum.NO);
        jdbc.update("UPDATE rounds SET deadline_at = UTC_TIMESTAMP(6) - INTERVAL 1 SECOND WHERE id = ?", p2.roundId());
        roundCommands.closeIfDue(p2.roomId(), p2.roundId());
        roundCommands.closeIfDue(p2.roomId(), p2.roundId());
        assertThat(jdbc.queryForObject("SELECT phase FROM rounds WHERE id = ?", String.class, p2.roundId()))
                .isEqualTo("CLOSED");
        assertThat(json.readValue(jdbc.queryForObject("SELECT tally_json FROM rounds WHERE id = ?",
                String.class, p2.roundId()), Tally.class)).isEqualTo(Tally.settle(4, 1, 1));
    }

    @Test
    void httpVotingEndpointsReturnContractShapes() throws Exception {
        Published p = publishNewRound(4);
        TestUser owner = p.users().getFirst();
        TestUser b = p.users().get(1);
        TestUser c = p.users().get(2);
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        String ownerToken = tokens.issue(owner.id(), now, now.plus(1, ChronoUnit.HOURS));
        String bToken = tokens.issue(b.id(), now, now.plus(1, ChronoUnit.HOURS));
        String cToken = tokens.issue(c.id(), now, now.plus(1, ChronoUnit.HOURS));

        mvc.perform(post("/api/v1/rooms/" + p.roomId() + "/rounds/" + p.roundId() + "/vote")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"vote_seconds\":60}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.current.phase").value("VOTING"))
                .andExpect(jsonPath("$.current.proposal.title").value("方案"))
                .andExpect(jsonPath("$.current.deadline_at").isNotEmpty())
                .andExpect(jsonPath("$.current.voted").value(false));

        mvc.perform(post("/api/v1/rooms/" + p.roomId() + "/rounds/" + p.roundId() + "/ballots")
                        .header("Authorization", "Bearer " + bToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"choice\":\"YES\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.current.voted").value(true));

        mvc.perform(post("/api/v1/rooms/" + p.roomId() + "/rounds/" + p.roundId() + "/ballots")
                        .header("Authorization", "Bearer " + bToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"choice\":\"NO\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_VOTED"));

        mvc.perform(post("/api/v1/rooms/" + p.roomId() + "/rounds/" + p.roundId() + "/ballots")
                        .header("Authorization", "Bearer " + cToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"choice\":\"NO\"}"))
                .andExpect(status().isOk());

        mvc.perform(post("/api/v1/rooms/" + p.roomId() + "/rounds/" + p.roundId() + "/end-vote")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.current.phase").value("CLOSED"))
                .andExpect(jsonPath("$.current.tally.yes").value(1))
                .andExpect(jsonPath("$.current.tally.no").value(1))
                .andExpect(jsonPath("$.current.tally.missed").value(2))
                .andExpect(jsonPath("$.current.tally.passed").value(false))
                .andExpect(jsonPath("$.current.deadline_at").value(org.hamcrest.Matchers.nullValue()));

        Published invalid = publishNewRound(4);
        String invalidToken = tokens.issue(invalid.users().getFirst().id(), now, now.plus(1, ChronoUnit.HOURS));
        mvc.perform(post("/api/v1/rooms/" + invalid.roomId() + "/rounds/" + invalid.roundId() + "/vote")
                        .header("Authorization", "Bearer " + invalidToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"vote_seconds\":20}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"));
    }
}
