package com.howtosay.business.modules.account.app.cmd.impl;

import com.howtosay.business.common.error.BusinessException;
import com.howtosay.business.common.error.ErrorCodeEnum;
import com.howtosay.business.common.utils.IdUtils;
import com.howtosay.business.infrastructure.security.SessionTokens;
import com.howtosay.business.modules.account.app.cmd.AccountCommandService;
import com.howtosay.business.modules.account.domain.entity.Account;
import com.howtosay.business.modules.account.domain.repository.AccountRepository;
import com.howtosay.business.modules.account.dto.cmd.CredentialsCommand;
import com.howtosay.business.modules.account.dto.result.SessionResult;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class AccountCommandServiceImpl implements AccountCommandService {
    private final AccountRepository accounts;
    private final PasswordEncoder passwords;
    private final SessionTokens tokens;
    private final String dummyHash;

    public AccountCommandServiceImpl(AccountRepository accounts, PasswordEncoder passwords, SessionTokens tokens) {
        this.accounts = accounts;
        this.passwords = passwords;
        this.tokens = tokens;
        this.dummyHash = passwords.encode(IdUtils.newId());
    }

    public SessionResult register(CredentialsCommand command) {
        var account = new Account(IdUtils.newId(), command.username(), passwords.encode(command.password()));
        var session = session(account);
        accounts.register(account);
        return session;
    }

    public SessionResult login(CredentialsCommand command) {
        var account = accounts.findByUsername(command.username());
        if (!passwords.matches(command.password(), account.map(Account::passwordHash).orElse(dummyHash))
                || account.isEmpty()) {
            throw new BusinessException(ErrorCodeEnum.UNAUTHORIZED, null, "用户名或密码错误");
        }
        return session(account.get());
    }

    private SessionResult session(Account account) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Instant expiry = now.plus(12, ChronoUnit.HOURS);
        return new SessionResult(tokens.issue(account.id(), now, expiry), account.id(), expiry);
    }
}
