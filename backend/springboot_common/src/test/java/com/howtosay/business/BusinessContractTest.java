package com.howtosay.business;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.howtosay.business.common.error.BusinessException;
import com.howtosay.business.modules.room.dto.resp.RoomResponse;
import com.howtosay.business.modules.round.assembler.RoundCommandAssembler;
import com.howtosay.business.modules.round.domain.value.Questionnaire;
import com.howtosay.business.modules.round.domain.value.Tally;
import com.howtosay.business.modules.round.dto.req.StartRoundRequest;
import com.howtosay.business.modules.round.infrastructure.security.AnswerReuseCipher;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import javax.crypto.AEADBadTagException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"agent.mode=stub", "spring.flyway.enabled=false",
        "JWT_SECRET=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "ANSWER_REUSE_KEY=BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB="})
@AutoConfigureMockMvc
class BusinessContractTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired AnswerReuseCipher cipher;

    @Test
    void protectedAndInvalidRequestsAreSafe() throws Exception {
        mvc.perform(get("/api/v1/rooms")).andExpect(status().isUnauthorized())
                .andExpect(header().string("Cache-Control", "no-store")).andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mvc.perform(post("/api/v1/auth/register").contentType("application/json")
                .content("{\"username\":123,\"password\":\"secret123\"}"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("secret123"))));
    }

    @Test
    void roomFixturesHaveExactResponseFields() throws Exception {
        var fixtures = json.readTree(Path.of("../../docs/infra/rooms.json").toFile());
        assertThat(fixtures.size()).isEqualTo(11);
        for (var fixture : fixtures) {
            var room = json.treeToValue(fixture, RoomResponse.class);
            assertThat(json.readTree(json.writeValueAsBytes(room)))
                    .isEqualTo(json.readTree(json.writeValueAsBytes(normalizeTimes(fixture))));
        }
    }

    private com.fasterxml.jackson.databind.JsonNode normalizeTimes(com.fasterxml.jackson.databind.JsonNode node) {
        if (node.isTextual() && node.asText().matches("\\d{4}-.*T.*[+]08:00")) {
            return json.getNodeFactory().textNode(java.time.OffsetDateTime.parse(node.asText()).toInstant().toString());
        }
        if (node.isArray()) {
            var array = json.createArrayNode();
            node.forEach(value -> array.add(normalizeTimes(value)));
            return array;
        }
        if (node.isObject()) {
            var object = json.createObjectNode();
            node.properties().forEach(p -> object.set(p.getKey(), normalizeTimes(p.getValue())));
            return object;
        }
        return node;
    }

    @Test
    void unicodeAndPreciseDuplicateField() throws Exception {
        var fixture = json.readTree(Path.of("../../docs/infra/examples.json").toFile()).get("StartRound");
        var input = json.treeToValue(fixture, StartRoundRequest.class);
        assertThat(RoundCommandAssembler.start("u", "g", input).collectSeconds()).isEqualTo(300);
        var section = new Questionnaire.Section("first", "🌙".repeat(20));
        var same = new Questionnaire.Section("second", " " + section.title());
        assertThatThrownBy(() -> new Questionnaire(List.of(section, same)))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.field()).isEqualTo("config.sections[1].title"));
    }

    @Test
    void previousAnswerMatchesByTitleAndPreservesBlanks() {
        var questionnaire = new Questionnaire(List.of(new Questionnaire.Section("b2"," B "),
                new Questionnaire.Section("d","D"), new Questionnaire.Section("c","C")));
        assertThat(questionnaire.matchPrevious(Map.of("A","a","B","40","C","")))
                .containsExactly(new Questionnaire.Entry("b2","40"), new Questionnaire.Entry("c",""));
        assertThat(Tally.settle(4,1,1).passed()).isFalse();
        assertThat(Tally.settle(4,2,1)).isEqualTo(new Tally(2,1,1,true));
    }

    @Test
    void ciphertextIsBoundToMembership() throws Exception {
        var owner = new AnswerReuseCipher.Scope("g","u",1,"r1");
        var copy = cipher.encrypt(owner, new byte[]{42});
        assertThat(cipher.decrypt(owner, copy)).containsExactly(42);
        assertThatThrownBy(() -> cipher.decrypt(new AnswerReuseCipher.Scope("g","u",2,"r1"), copy))
                .isInstanceOf(IllegalStateException.class).hasCauseInstanceOf(AEADBadTagException.class);
    }
}
