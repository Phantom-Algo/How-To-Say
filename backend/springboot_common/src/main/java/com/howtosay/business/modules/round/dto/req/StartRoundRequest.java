package com.howtosay.business.modules.round.dto.req;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;

public record StartRoundRequest(@JsonProperty(value = "previous_round_id", required = true) String previousRoundId,
                                @NotNull String expectedGoal, @NotNull @Valid Config config) {
    public record Config(@NotNull String prompt, @NotNull String notice,
                         @NotNull @Size(min = 1, max = 10) List<@NotNull @Valid Section> sections,
                         @NotNull @Min(30) @Max(1800) Integer collectSeconds) {}
    public record Section(@NotNull String key, @NotNull String title) {}
}
