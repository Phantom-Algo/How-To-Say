package com.howtosay.business;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.howtosay.business.common.error.BusinessException;
import com.howtosay.business.common.error.ErrorCodeEnum;
import com.howtosay.business.infrastructure.cache.AttemptLimiter;
import com.howtosay.business.infrastructure.security.SessionTokens;
import com.howtosay.business.modules.account.app.cmd.AccountCommandService;
import com.howtosay.business.modules.account.app.cmd.impl.AccountCommandServiceImpl;
import com.howtosay.business.modules.account.assembler.AccountAssembler;
import com.howtosay.business.modules.account.controller.AccountController;
import com.howtosay.business.modules.account.domain.entity.Account;
import com.howtosay.business.modules.account.domain.repository.AccountRepository;
import com.howtosay.business.modules.account.dto.cmd.CredentialsCommand;
import com.howtosay.business.modules.account.dto.req.CredentialsRequest;
import com.howtosay.business.modules.account.dto.resp.SessionResponse;
import com.howtosay.business.modules.account.dto.result.SessionResult;
import com.howtosay.business.modules.account.infrastructure.dataobject.UserDO;
import com.howtosay.business.modules.account.infrastructure.mapper.UserMapper;
import com.howtosay.business.modules.account.infrastructure.repository.AccountRepositoryImpl;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class AccountModuleTest {
    @Test
    void registerHashesPasswordAndIssuesTwelveHourSession() {
        var accounts = mock(AccountRepository.class);
        var encoder = mock(PasswordEncoder.class);
        var tokens = mock(SessionTokens.class);
        when(encoder.encode(anyString())).thenAnswer(invocation -> "hash:" + invocation.getArgument(0));
        when(tokens.issue(anyString(), any(Instant.class), any(Instant.class))).thenReturn("jwt-token");

        var service = new AccountCommandServiceImpl(accounts, encoder, tokens);
        var result = service.register(new CredentialsCommand("alice", "secret123"));

        var saved = ArgumentCaptor.forClass(Account.class);
        verify(accounts).register(saved.capture());
        assertThat(saved.getValue().username()).isEqualTo("alice");
        assertThat(saved.getValue().passwordHash()).isEqualTo("hash:secret123");
        assertThat(saved.getValue().id()).isNotBlank().hasSizeLessThanOrEqualTo(64);

        var issued = ArgumentCaptor.forClass(Instant.class);
        var expires = ArgumentCaptor.forClass(Instant.class);
        verify(tokens).issue(eq(saved.getValue().id()), issued.capture(), expires.capture());
        assertThat(Duration.between(issued.getValue(), expires.getValue())).isEqualTo(Duration.ofHours(12));
        assertThat(issued.getValue().getNano()).isZero();
        assertThat(result.accessToken()).isEqualTo("jwt-token");
        assertThat(result.userId()).isEqualTo(saved.getValue().id());
        assertThat(result.expiresAt()).isEqualTo(expires.getValue());
    }

    @Test
    void registerPropagatesUsernameTaken() {
        var accounts = mock(AccountRepository.class);
        var encoder = mock(PasswordEncoder.class);
        var tokens = mock(SessionTokens.class);
        when(encoder.encode(anyString())).thenReturn("hash");
        when(tokens.issue(anyString(), any(Instant.class), any(Instant.class))).thenReturn("token");
        doThrow(new BusinessException(ErrorCodeEnum.USERNAME_TAKEN)).when(accounts).register(any());

        var service = new AccountCommandServiceImpl(accounts, encoder, tokens);
        assertThatThrownBy(() -> service.register(new CredentialsCommand("alice", "secret123")))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.code()).isEqualTo(ErrorCodeEnum.USERNAME_TAKEN));
    }

    @Test
    void loginSuccessReturnsExistingAccountSession() {
        var accounts = mock(AccountRepository.class);
        var encoder = mock(PasswordEncoder.class);
        var tokens = mock(SessionTokens.class);
        when(encoder.encode(anyString())).thenReturn("dummy");
        when(accounts.findByUsername("alice")).thenReturn(Optional.of(new Account("user-1", "alice", "hash")));
        when(encoder.matches("secret123", "hash")).thenReturn(true);
        when(tokens.issue(anyString(), any(Instant.class), any(Instant.class))).thenReturn("jwt-token");

        var service = new AccountCommandServiceImpl(accounts, encoder, tokens);
        var result = service.login(new CredentialsCommand("alice", "secret123"));

        assertThat(result.userId()).isEqualTo("user-1");
        assertThat(result.accessToken()).isEqualTo("jwt-token");
    }

    @Test
    void loginUsesUniformErrorForWrongPasswordAndUnknownUser() {
        var accounts = mock(AccountRepository.class);
        var encoder = mock(PasswordEncoder.class);
        var tokens = mock(SessionTokens.class);
        when(encoder.encode(anyString())).thenReturn("dummy");
        when(accounts.findByUsername("alice")).thenReturn(Optional.of(new Account("user-1", "alice", "hash")));
        when(encoder.matches("wrong-pass", "hash")).thenReturn(false);
        when(accounts.findByUsername("ghost")).thenReturn(Optional.empty());
        when(encoder.matches("secret123", "dummy")).thenReturn(false);

        var service = new AccountCommandServiceImpl(accounts, encoder, tokens);
        for (CredentialsCommand command : new CredentialsCommand[]{
                new CredentialsCommand("alice", "wrong-pass"),
                new CredentialsCommand("ghost", "secret123")}) {
            assertThatThrownBy(() -> service.login(command))
                    .isInstanceOfSatisfying(BusinessException.class, error -> {
                        assertThat(error.code()).isEqualTo(ErrorCodeEnum.UNAUTHORIZED);
                        assertThat(error.code().status).isEqualTo(401);
                        assertThat(error.getMessage()).isEqualTo("用户名或密码错误");
                    });
        }
        verify(tokens, never()).issue(anyString(), any(Instant.class), any(Instant.class));
    }

    @Test
    void passwordLengthCountsUnicodeCodePoints() {
        assertThat(AccountAssembler.toCommand(new CredentialsRequest("alice", "a".repeat(8))).password())
                .hasSize(8);
        assertThat(AccountAssembler.toCommand(new CredentialsRequest("alice", "a".repeat(72))).password())
                .hasSize(72);
        assertThat(AccountAssembler.toCommand(new CredentialsRequest("alice", "🌙".repeat(72))).password())
                .isEqualTo("🌙".repeat(72));

        for (String invalid : new String[]{"a".repeat(7), "a".repeat(73), "🌙".repeat(73)}) {
            assertThatThrownBy(() -> AccountAssembler.toCommand(new CredentialsRequest("alice", invalid)))
                    .isInstanceOfSatisfying(BusinessException.class, error -> {
                        assertThat(error.code()).isEqualTo(ErrorCodeEnum.INVALID_INPUT);
                        assertThat(error.field()).isEqualTo("password");
                    });
        }
    }

    @Test
    void repositoryMapsRowsAndDuplicateUsername() {
        var mapper = mock(UserMapper.class);
        var repository = new AccountRepositoryImpl(mapper);

        repository.register(new Account("id-1", "alice", "hash"));
        var inserted = ArgumentCaptor.forClass(UserDO.class);
        verify(mapper).insert(inserted.capture());
        assertThat(inserted.getValue().id).isEqualTo("id-1");
        assertThat(inserted.getValue().username).isEqualTo("alice");
        assertThat(inserted.getValue().passwordHash).isEqualTo("hash");

        var row = new UserDO();
        row.id = "id-1";
        row.username = "alice";
        row.passwordHash = "hash";
        when(mapper.selectOne(any())).thenReturn(row);
        assertThat(repository.findByUsername("alice")).contains(new Account("id-1", "alice", "hash"));

        doThrow(new DuplicateKeyException("duplicate")).when(mapper).insert(any(UserDO.class));
        assertThatThrownBy(() -> repository.register(new Account("id-2", "alice", "hash")))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.code()).isEqualTo(ErrorCodeEnum.USERNAME_TAKEN));
    }

    @Test
    void controllerTrimsUsernameAndForwardsRateLimitSource() {
        var commands = mock(AccountCommandService.class);
        var limiter = mock(AttemptLimiter.class);
        var controller = new AccountController(commands, limiter);
        var expiry = Instant.parse("2026-12-19T10:00:00Z");
        when(commands.register(any())).thenReturn(new SessionResult("token", "id-1", expiry));

        var http = new MockHttpServletRequest();
        http.setRemoteAddr("127.0.0.1");
        http.addHeader("X-HTS-Source", "10.0.0.8");
        var response = controller.register(new CredentialsRequest(" alice ", "secret123"), http);

        verify(limiter).check("register", "alice", "10.0.0.8");
        verify(commands).register(new CredentialsCommand("alice", "secret123"));
        assertThat(response).isEqualTo(new SessionResponse("token", "id-1", expiry));
    }

    @Test
    void sessionResponseSerializesOnlyContractFields() throws Exception {
        var mapper = new ObjectMapper().findAndRegisterModules()
                .setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);
        var tree = mapper.readTree(mapper.writeValueAsString(
                new SessionResponse("token", "id-1", Instant.parse("2026-12-19T10:00:00Z"))));
        var fields = new ArrayList<String>();
        tree.fieldNames().forEachRemaining(fields::add);
        assertThat(fields).containsExactlyInAnyOrder("access_token", "user_id", "expires_at");
    }
}
