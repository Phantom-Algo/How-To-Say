package com.howtosay.business.modules.round.dto.req;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;

public record AnswerRequest(@NotNull @Size(min = 1, max = 10) List<@NotNull @Valid Entry> entries) {
    public record Entry(@NotNull String key, @NotNull String text) {
        @Override public String toString() { return "Entry[redacted]"; }
    }
}
