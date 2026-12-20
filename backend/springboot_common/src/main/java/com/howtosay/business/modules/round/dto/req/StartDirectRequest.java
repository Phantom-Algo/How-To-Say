package com.howtosay.business.modules.round.dto.req;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;

public record StartDirectRequest(@JsonProperty(value = "previous_round_id", required = true) String previousRoundId,
                                 @NotNull String expectedGoal, @NotNull String prompt) {}
