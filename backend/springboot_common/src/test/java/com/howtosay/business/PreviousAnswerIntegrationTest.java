package com.howtosay.business;

import com.howtosay.business.common.error.BusinessException;
import com.howtosay.business.common.error.ErrorCodeEnum;
import com.howtosay.business.infrastructure.security.SessionTokens;
import com.howtosay.business.modules.room.app.cmd.RoomCommandService;
import com.howtosay.business.modules.room.dto.cmd.RoomCommand;
import com.howtosay.business.modules.round.app.cmd.RoundCommandService;
import com.howtosay.business.modules.round.app.query.RoundQueryService;
import com.howtosay.business.modules.round.assembler.RoundCommandAssembler;
import com.howtosay.business.modules.round.domain.value.Questionnaire;
import com.howtosay.business.modules.round.dto.query.PreviousAnswerQuery;
import com.howtosay.business.modules.round.dto.req.StartRoundRequest;
import java.time.Instant;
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
class PreviousAnswerIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired RoomCommandService roomCommands;
    @Autowired RoundCommandService roundCommands;
    @Autowired RoundQueryService roundQueries;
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

    private String openRoom(TestUser owner, TestUser... others) {
        String roomId = roomCommands.createRoom(owner.id(), "今晚去哪吃");
        for (TestUser other : others) {
            jdbc.update("INSERT INTO room_members(room_id, user_id, membership_epoch, joined_after_seq) "
                    + "VALUES(?, ?, 1, 0)", roomId, other.id());
        }
        return roomId;
    }

    private String startRound(TestUser owner, String roomId, String previousRoundId,
                              List<StartRoundRequest.Section> sections) {
        var request = new StartRoundRequest(previousRoundId, "今晚去哪吃",
                new StartRoundRequest.Config("提示", "公告", sections, 300));
        roundCommands.startRound(RoundCommandAssembler.start(owner.id(), roomId, request));
        return jdbc.queryForObject("SELECT current_round_id FROM rooms WHERE room_id = ?", String.class, roomId);
    }

    private void submit(TestUser user, String roomId, String roundId, String... texts) {
        var sections = jdbc.queryForObject("SELECT config_json FROM rounds WHERE id = ?", String.class, roundId);
        try {
            var config = new com.fasterxml.jackson.databind.ObjectMapper().readTree(sections);
            var nodes = config.get("sections");
            var entries = new java.util.ArrayList<Questionnaire.Entry>();
            for (int i = 0; i < nodes.size(); i++) {
                entries.add(new Questionnaire.Entry(nodes.get(i).get("key").asText(), texts[i]));
            }
            roundCommands.submitAnswer(new com.howtosay.business.modules.round.dto.cmd.RoundCommand(
                    user.id(), roomId, roundId), entries);
        } catch (Exception error) {
            throw new RuntimeException(error);
        }
    }

    @Test
    void previousAnswerMatchesCurrentTitlesAndPreservesBlankStrings() throws Exception {
        TestUser owner = user("owner");
        TestUser b = user("memberb");
        TestUser c = user("memberc");
        String roomId = openRoom(owner, b, c);
        List<StartRoundRequest.Section> round1Sections = List.of(
                new StartRoundRequest.Section("a1", "A"),
                new StartRoundRequest.Section("b1", "B"),
                new StartRoundRequest.Section("c1", "C"));
        String round1 = startRound(owner, roomId, null, round1Sections);
        submit(b, roomId, round1, "甲", "乙", "");
        jdbc.update("UPDATE rounds SET phase = 'PUBLISHED' WHERE id = ?", round1);

        String round2 = startRound(owner, roomId, round1, List.of(
                new StartRoundRequest.Section("b2", " B "),
                new StartRoundRequest.Section("d2", "D"),
                new StartRoundRequest.Section("c2", "C")));

        var view = roundQueries.previousAnswer(new PreviousAnswerQuery(b.id(), roomId, round2));
        assertThat(view.sourceRoundId()).isEqualTo(round1);
        assertThat(view.entries()).containsExactly(
                new Questionnaire.Entry("b2", "乙"),
                new Questionnaire.Entry("c2", ""));

        // owner did not submit round1 -> no previous copy
        var ownerView = roundQueries.previousAnswer(new PreviousAnswerQuery(owner.id(), roomId, round2));
        assertThat(ownerView.sourceRoundId()).isNull();
        assertThat(ownerView.entries()).isEmpty();

        // HTTP contract
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        String token = tokens.issue(b.id(), now, now.plus(1, ChronoUnit.HOURS));
        mvc.perform(get("/api/v1/rooms/" + roomId + "/rounds/" + round2 + "/previous-answer")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.source_round_id").value(round1))
                .andExpect(jsonPath("$.entries[0].key").value("b2"))
                .andExpect(jsonPath("$.entries[0].text").value("乙"))
                .andExpect(jsonPath("$.entries[1].key").value("c2"))
                .andExpect(jsonPath("$.entries[1].text").value(""));
    }

    @Test
    void previousAnswerTitleMatchingRulesAndEmptyPreviousSubmission() {
        TestUser owner = user("owner");
        TestUser b = user("memberb");
        TestUser c = user("memberc");
        String roomId = openRoom(owner, b, c);
        String round1 = startRound(owner, roomId, null, List.of(
                new StartRoundRequest.Section("a", "预算"),
                new StartRoundRequest.Section("b", "地点")));
        submit(b, roomId, round1, "40 元", ""); // B left blank, full-empty-like for one; submit all blank for c
        submit(c, roomId, round1, "", "");
        jdbc.update("UPDATE rounds SET phase = 'PUBLISHED' WHERE id = ?", round1);

        String round2 = startRound(owner, roomId, round1, List.of(
                new StartRoundRequest.Section("x", "人均预算"),
                new StartRoundRequest.Section("y", " 地点 ")));
        var bView = roundQueries.previousAnswer(new PreviousAnswerQuery(b.id(), roomId, round2));
        assertThat(bView.sourceRoundId()).isEqualTo(round1);
        assertThat(bView.entries()).containsExactly(new Questionnaire.Entry("y", ""));
        // different title "预算" -> "人均预算" is not matched

        // c submitted all blanks in round1: both current matching titles returned with ""
        jdbc.update("UPDATE rounds SET phase = 'PUBLISHED' WHERE id = ?", round2);
        String round3 = startRound(owner, roomId, round2, List.of(
                new StartRoundRequest.Section("x3", "人均预算"),
                new StartRoundRequest.Section("y3", "地点")));
        // c did not submit round2 -> no copy for round2; read round3 returns none (not round1)
        var cView = roundQueries.previousAnswer(new PreviousAnswerQuery(c.id(), roomId, round3));
        assertThat(cView.sourceRoundId()).isNull();
        assertThat(cView.entries()).isEmpty();

        // fresh room to test all-empty previous copy matching
        TestUser owner2 = user("owner2");
        TestUser d = user("memberd");
        TestUser e = user("membere");
        String room2 = openRoom(owner2, d, e);
        String r1 = startRound(owner2, room2, null, List.of(
                new StartRoundRequest.Section("k1", "甲题"),
                new StartRoundRequest.Section("k2", "乙题")));
        submit(d, room2, r1, "", "");
        jdbc.update("UPDATE rounds SET phase = 'PUBLISHED' WHERE id = ?", r1);
        String r2 = startRound(owner2, room2, r1, List.of(
                new StartRoundRequest.Section("n1", "甲题"),
                new StartRoundRequest.Section("n2", "乙题")));
        var allEmpty = roundQueries.previousAnswer(new PreviousAnswerQuery(d.id(), room2, r2));
        assertThat(allEmpty.sourceRoundId()).isEqualTo(r1);
        assertThat(allEmpty.entries()).containsExactly(
                new Questionnaire.Entry("n1", ""),
                new Questionnaire.Entry("n2", ""));
        assertThat(roundQueries.previousAnswer(new PreviousAnswerQuery(e.id(), room2, r2)).sourceRoundId())
                .isNull();
    }

    @Test
    void previousAnswerRejectsDisallowedStates() {
        TestUser owner = user("owner");
        TestUser b = user("memberb");
        TestUser c = user("memberc");
        String roomId = openRoom(owner, b, c);
        String round1 = startRound(owner, roomId, null, List.of(
                new StartRoundRequest.Section("a", "A"), new StartRoundRequest.Section("b", "B")));

        // first round -> no previous
        var first = roundQueries.previousAnswer(new PreviousAnswerQuery(b.id(), roomId, round1));
        assertThat(first.sourceRoundId()).isNull();
        assertThat(first.entries()).isEmpty();

        // submitted current -> ALREADY_SUBMITTED
        submit(b, roomId, round1, "x", "y");
        assertBusiness(() -> roundQueries.previousAnswer(
                new PreviousAnswerQuery(b.id(), roomId, round1)), ErrorCodeEnum.ALREADY_SUBMITTED);

        // non-current round -> STALE_ROUND
        assertBusiness(() -> roundQueries.previousAnswer(
                new PreviousAnswerQuery(b.id(), roomId, "other-round")), ErrorCodeEnum.STALE_ROUND);

        // deadline passed -> DEADLINE_PASSED (read-only, phase stays COLLECTING)
        jdbc.update("UPDATE rounds SET deadline_at = UTC_TIMESTAMP(6) WHERE id = ?", round1);
        assertBusiness(() -> roundQueries.previousAnswer(
                new PreviousAnswerQuery(c.id(), roomId, round1)), ErrorCodeEnum.DEADLINE_PASSED);
        assertThat(jdbc.queryForObject("SELECT phase FROM rounds WHERE id = ?", String.class, round1))
                .isEqualTo("COLLECTING");

        TestUser mid = user("mid");
        jdbc.update("INSERT INTO room_members(room_id, user_id, membership_epoch, joined_after_seq) "
                + "VALUES(?, ?, 1, 0)", roomId, mid.id());
        assertBusiness(() -> roundQueries.previousAnswer(
                new PreviousAnswerQuery(mid.id(), roomId, round1)), ErrorCodeEnum.DEADLINE_PASSED);

        // restore deadline; test non-eligible and forbidden
        jdbc.update("UPDATE rounds SET deadline_at = UTC_TIMESTAMP(6) + INTERVAL 5 MINUTE WHERE id = ?", round1);
        assertBusiness(() -> roundQueries.previousAnswer(
                new PreviousAnswerQuery(mid.id(), roomId, round1)), ErrorCodeEnum.NOT_ELIGIBLE);
        TestUser outsider = user("outsider");
        assertBusiness(() -> roundQueries.previousAnswer(
                new PreviousAnswerQuery(outsider.id(), roomId, round1)), ErrorCodeEnum.FORBIDDEN);

        // BAD_PHASE when not collecting
        jdbc.update("UPDATE rounds SET phase = 'PUBLISHED' WHERE id = ?", round1);
        assertBusiness(() -> roundQueries.previousAnswer(
                new PreviousAnswerQuery(c.id(), roomId, round1)), ErrorCodeEnum.BAD_PHASE);

        // dissolved
        jdbc.update("UPDATE rooms SET dissolved_at = UTC_TIMESTAMP(6) WHERE room_id = ?", roomId);
        assertBusiness(() -> roundQueries.previousAnswer(
                new PreviousAnswerQuery(c.id(), roomId, round1)), ErrorCodeEnum.DISSOLVED);
    }

    private void assertBusiness(Runnable action, ErrorCodeEnum code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.code()).isEqualTo(code));
    }
}
