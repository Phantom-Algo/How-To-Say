package com.howtosay.business.common.web;

import com.howtosay.business.common.error.BusinessException;
import com.howtosay.business.common.error.ErrorCodeEnum;
import com.howtosay.business.modules.account.dto.req.CredentialsRequest;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ApiExceptionHandlerTest {
    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void decisionFailureCodeMapsToControlledHttpError() {
        for (var code : new ErrorCodeEnum[]{ErrorCodeEnum.UPSTREAM, ErrorCodeEnum.INVALID_RESULT, ErrorCodeEnum.TIMEOUT}) {
            var response = handler.business(new BusinessException(code));
            assertThat(response.getStatusCode().value()).isEqualTo(code.status);
            assertThat(response.getBody().code()).isEqualTo(code);
            assertThat(response.getBody().message()).isEqualTo("生成失败，请稍后重试");
        }
    }

    @Test
    void constraintViolationMapsToFieldInputError() {
        var validator = Validation.buildDefaultValidatorFactory().getValidator();
        var violations = validator.validate(new CredentialsRequest(" ab ", "secret123"));
        var response = handler.constraint(new ConstraintViolationException(violations));
        assertThat(response.getStatusCode().value()).isEqualTo(422);
        assertThat(response.getBody().code().name()).isEqualTo("INVALID_INPUT");
        assertThat(response.getBody().field()).isEqualTo("username");
        assertThat(response.getBody().message()).isNotBlank();
    }

    @Test
    void missingResourceMapsToNotFound() {
        var response = handler.missing();
        assertThat(response.getStatusCode().value()).isEqualTo(404);
        assertThat(response.getBody().code().name()).isEqualTo("NOT_FOUND");
        assertThat(response.getBody().field()).isNull();
    }

    @Test
    void unexpectedFailureDoesNotExposeInternalMessage() {
        var response = handler.unexpected();
        assertThat(response.getStatusCode().value()).isEqualTo(500);
        assertThat(response.getBody().code().name()).isEqualTo("INTERNAL");
        assertThat(response.getBody().message()).isEqualTo("服务暂时不可用");
    }
}
