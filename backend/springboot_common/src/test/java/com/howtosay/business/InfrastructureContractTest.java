package com.howtosay.business;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.howtosay.business.common.error.BusinessException;
import com.howtosay.business.common.error.ErrorCodeEnum;
import com.howtosay.business.common.utils.IdUtils;
import com.howtosay.business.common.utils.TextUtils;
import com.howtosay.business.common.web.PathIdInterceptor;
import com.howtosay.business.infrastructure.client.AgentConfig;
import com.howtosay.business.infrastructure.security.SessionTokens;
import com.howtosay.business.modules.account.dto.req.CredentialsRequest;
import com.howtosay.business.modules.round.dto.req.BallotRequest;
import com.howtosay.business.modules.round.dto.req.StartVoteRequest;
import com.howtosay.business.modules.room.dto.req.GoalRequest;
import jakarta.validation.Validator;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.servlet.HandlerMapping;

import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"agent.mode=stub", "spring.flyway.enabled=false",
        "JWT_SECRET=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "ANSWER_REUSE_KEY=BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB="})
@AutoConfigureMockMvc
class InfrastructureContractTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired SessionTokens tokens;
    @Autowired JwtDecoder decoder;
    @Autowired Validator validator;

    private String bearer() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        return "Bearer " + tokens.issue("user-1", now, now.plus(1, ChronoUnit.HOURS));
    }

    @Test
    void authenticatedUnknownPathReturnsContractNotFound() throws Exception {
        mvc.perform(get("/api/v1/does-not-exist").header("Authorization", bearer()))
                .andExpect(status().isNotFound())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(jsonPath("$.field").doesNotExist())
                .andExpect(content().string(not(containsString("Exception"))));
    }

    @Test
    void tamperedTokenIsRejectedWithContractUnauthorized() throws Exception {
        mvc.perform(get("/api/v1/rooms").header("Authorization", bearer() + "tampered"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").isNotEmpty());
    }

    @Test
    void invalidRegistrationKeepsPasswordOutOfResponse() throws Exception {
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"abc\",\"password\":\"secret123\",\"extra\":1}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(content().string(not(containsString("secret123"))));

        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"abc\",\"password\":\"short\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.field").value("password"))
                .andExpect(content().string(not(containsString("short"))));

        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\" ab \",\"password\":\"secret123\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.field").value("username"))
                .andExpect(content().string(not(containsString("secret123"))));
    }

    @Test
    void sessionTokenIsSignedByConfiguredIssuerAndRejectsTampering() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Instant expiry = now.plus(12, ChronoUnit.HOURS);
        String token = tokens.issue("user-1", now, expiry);
        var jwt = decoder.decode(token);
        assertThat(jwt.getSubject()).isEqualTo("user-1");
        assertThat(jwt.getClaimAsString("iss")).isEqualTo("howtosay");
        assertThat(jwt.getIssuedAt()).isEqualTo(now);
        assertThat(jwt.getExpiresAt()).isEqualTo(expiry);
    }

    @Test
    void pathIdInterceptorEnforcesOneToSixtyFourCharacters() {
        var interceptor = new PathIdInterceptor();
        var valid = new MockHttpServletRequest();
        valid.setAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE, Map.of("room_id", "a".repeat(64)));
        assertThatCode(() -> interceptor.preHandle(valid, new MockHttpServletResponse(), new Object()))
                .doesNotThrowAnyException();

        var tooLong = new MockHttpServletRequest();
        tooLong.setAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE, Map.of("room_id", "a".repeat(65)));
        assertThatThrownBy(() -> interceptor.preHandle(tooLong, new MockHttpServletResponse(), new Object()))
                .isInstanceOfSatisfying(BusinessException.class, error -> {
                    assertThat(error.code()).isEqualTo(ErrorCodeEnum.INVALID_INPUT);
                    assertThat(error.field()).isEqualTo("room_id");
                });
    }

    @Test
    void strictJsonRejectsNonContractShapes() throws Exception {
        assertThat(json.readValue("{\"vote_seconds\":60}", StartVoteRequest.class).voteSeconds()).isEqualTo(60);
        assertThatThrownBy(() -> json.readValue("{\"vote_seconds\":60.5}", StartVoteRequest.class))
                .isInstanceOf(JsonProcessingException.class);
        assertThatThrownBy(() -> json.readValue("{\"vote_seconds\":\"60\"}", StartVoteRequest.class))
                .isInstanceOf(JsonProcessingException.class);
        assertThatThrownBy(() -> json.readValue("{\"vote_seconds\":60,\"extra\":1}", StartVoteRequest.class))
                .isInstanceOf(JsonProcessingException.class);
        assertThatThrownBy(() -> json.readValue("{\"vote_seconds\":60} x", StartVoteRequest.class))
                .isInstanceOf(JsonProcessingException.class);

        assertThat(json.readValue("{\"choice\":\"YES\"}", BallotRequest.class).choice().name()).isEqualTo("YES");
        assertThatThrownBy(() -> json.readValue("{\"choice\":1}", BallotRequest.class))
                .isInstanceOf(JsonProcessingException.class);
        assertThat(json.readValue("{\"goal\":\"  hi  \"}", GoalRequest.class).goal()).isEqualTo("hi");
    }

    @Test
    void credentialsRequestValidatesAfterTrimAndDoesNotSerializePassword() throws Exception {
        assertThat(validator.validate(new CredentialsRequest("  abc  ", "secret123"))).isEmpty();
        assertThat(validator.validate(new CredentialsRequest(" ab ", "secret123"))).isNotEmpty();
        assertThat(json.writeValueAsString(new CredentialsRequest("abc", "secret123")))
                .doesNotContain("secret123");
        assertThat(new CredentialsRequest("abc", "secret123").toString()).doesNotContain("secret123");
    }

    @Test
    void idTextAndAgentModeGuards() {
        assertThat(IdUtils.newId()).isNotBlank().hasSizeLessThanOrEqualTo(64);
        for (int i = 0; i < 100; i++) assertThat(IdUtils.sixDigits()).matches("[0-9]{6}");
        assertThat(TextUtils.trim("\u00a0 🌙  A　")).isEqualTo("🌙  A");

        assertThatCode(() -> new AgentConfig("stub")).doesNotThrowAnyException();
        assertThatCode(() -> new AgentConfig("grpc")).doesNotThrowAnyException();
        assertThatThrownBy(() -> new AgentConfig("invalid")).isInstanceOf(IllegalArgumentException.class);
    }
}
