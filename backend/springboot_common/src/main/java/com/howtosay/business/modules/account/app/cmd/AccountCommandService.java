package com.howtosay.business.modules.account.app.cmd;

import com.howtosay.business.modules.account.dto.cmd.CredentialsCommand;
import com.howtosay.business.modules.account.dto.result.SessionResult;

public interface AccountCommandService {
    SessionResult register(CredentialsCommand command);
    SessionResult login(CredentialsCommand command);
}
