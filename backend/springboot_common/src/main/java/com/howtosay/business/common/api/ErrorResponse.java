package com.howtosay.business.common.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.howtosay.business.common.error.ErrorCodeEnum;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ErrorResponse(ErrorCodeEnum code, String message, String field) {
    public ErrorResponse(ErrorCodeEnum code) {
        this(code, code.message, null);
    }
}
