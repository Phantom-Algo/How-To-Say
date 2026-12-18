package com.howtosay.business.modules.account.dto.cmd;

public record CredentialsCommand(String username, String password) {
    @Override public String toString() { return "CredentialsCommand[redacted]"; }
}
