package com.howtosay.business.modules.account.assembler;

import com.howtosay.business.common.utils.TextUtils;
import com.howtosay.business.modules.account.dto.cmd.CredentialsCommand;
import com.howtosay.business.modules.account.dto.req.CredentialsRequest;
import com.howtosay.business.modules.account.dto.resp.SessionResponse;
import com.howtosay.business.modules.account.dto.result.SessionResult;

public final class AccountAssembler {
    private AccountAssembler() {}

    public static CredentialsCommand toCommand(CredentialsRequest request) {
        return new CredentialsCommand(request.username(), TextUtils.requireLength("password", request.password(), 8, 72));
    }

    public static SessionResponse toResponse(SessionResult session) {
        return new SessionResponse(session.accessToken(), session.userId(), session.expiresAt());
    }
}
