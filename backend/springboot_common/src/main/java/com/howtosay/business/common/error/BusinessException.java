package com.howtosay.business.common.error;

public final class BusinessException extends RuntimeException {
    private final ErrorCodeEnum code;
    private final String field;

    public BusinessException(ErrorCodeEnum code) {
        this(code, null, code.message);
    }

    /** Only pass fixed public messages. Never include rejected values or upstream details. */
    public BusinessException(ErrorCodeEnum code, String field, String publicMessage) {
        super(publicMessage);
        this.code = code;
        this.field = field;
    }

    public ErrorCodeEnum code() { return code; }
    public String field() { return field; }
}
