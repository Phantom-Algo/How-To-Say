package com.howtosay.business.modules.account.dto.req;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.howtosay.business.common.utils.TextUtils;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record CredentialsRequest(
        @NotNull @Pattern(regexp = "[A-Za-z0-9_一-鿿]{3,24}") String username,
        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY) @NotNull String password) {
    public CredentialsRequest {
        username = TextUtils.trim(username);
    }

    @Override public String toString() { return "CredentialsRequest[redacted]"; }
}
