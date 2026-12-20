package com.howtosay.business.common.web;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.howtosay.business.common.api.ErrorResponse;
import com.howtosay.business.common.error.BusinessException;
import com.howtosay.business.common.error.ErrorCodeEnum;
import jakarta.validation.ConstraintViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import static com.howtosay.business.common.error.ErrorCodeEnum.*;

@RestControllerAdvice
public class ApiExceptionHandler {
    @ExceptionHandler
    ResponseEntity<ErrorResponse> business(BusinessException error) {
        return ResponseEntity.status(error.code().status)
                .body(new ErrorResponse(error.code(), error.getMessage(), error.field()));
    }

    @ExceptionHandler
    ResponseEntity<ErrorResponse> invalid(MethodArgumentNotValidException error) {
        var field = error.getBindingResult().getFieldError();
        if (field == null) return failure(INVALID_INPUT);
        String path = PropertyNamingStrategies.SnakeCaseStrategy.INSTANCE.translate(field.getField());
        return ResponseEntity.status(422).body(new ErrorResponse(INVALID_INPUT, INVALID_INPUT.message, path));
    }

    @ExceptionHandler
    ResponseEntity<ErrorResponse> constraint(ConstraintViolationException error) {
        String path = error.getConstraintViolations().stream()
                .findFirst()
                .map(v -> PropertyNamingStrategies.SnakeCaseStrategy.INSTANCE
                        .translate(v.getPropertyPath().toString()))
                .filter(value -> !value.isBlank())
                .orElse(null);
        return ResponseEntity.status(422).body(new ErrorResponse(INVALID_INPUT, INVALID_INPUT.message, path));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, HandlerMethodValidationException.class,
            MethodArgumentTypeMismatchException.class, org.springframework.web.bind.ServletRequestBindingException.class,
            org.springframework.web.HttpMediaTypeNotSupportedException.class})
    ResponseEntity<ErrorResponse> invalidInput() {
        return failure(INVALID_INPUT);
    }

    @ExceptionHandler({NoHandlerFoundException.class, NoResourceFoundException.class,
            org.springframework.web.HttpRequestMethodNotSupportedException.class})
    ResponseEntity<ErrorResponse> missing() {
        return failure(NOT_FOUND);
    }

    @ExceptionHandler(org.springframework.security.access.AccessDeniedException.class)
    ResponseEntity<ErrorResponse> forbidden() {
        return failure(FORBIDDEN);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ErrorResponse> unexpected() {
        return failure(INTERNAL);
    }

    private ResponseEntity<ErrorResponse> failure(ErrorCodeEnum code) {
        return ResponseEntity.status(code.status).body(new ErrorResponse(code));
    }
}
