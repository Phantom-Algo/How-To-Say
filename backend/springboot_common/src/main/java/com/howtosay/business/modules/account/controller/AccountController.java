package com.howtosay.business.modules.account.controller;

import com.howtosay.business.infrastructure.cache.AttemptLimiter;
import com.howtosay.business.common.web.ClientAddress;
import com.howtosay.business.modules.account.app.cmd.AccountCommandService;
import com.howtosay.business.modules.account.dto.req.CredentialsRequest;
import com.howtosay.business.modules.account.dto.resp.SessionResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import static com.howtosay.business.modules.account.assembler.AccountAssembler.*;

@RestController
@RequestMapping("/api/v1/auth")
public record AccountController(AccountCommandService accounts, AttemptLimiter limiter) {
    @PostMapping("/register")
    public SessionResponse register(@Valid @RequestBody CredentialsRequest input, HttpServletRequest http) {
        limiter.check("register", input.username(), ClientAddress.source(http));
        return toResponse(accounts.register(toCommand(input)));
    }

    @PostMapping("/login")
    public SessionResponse login(@Valid @RequestBody CredentialsRequest input, HttpServletRequest http) {
        limiter.check("login", input.username(), ClientAddress.source(http));
        return toResponse(accounts.login(toCommand(input)));
    }
}
