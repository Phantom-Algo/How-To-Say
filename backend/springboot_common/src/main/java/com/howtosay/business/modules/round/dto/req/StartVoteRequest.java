package com.howtosay.business.modules.round.dto.req;

import jakarta.validation.constraints.*;

public record StartVoteRequest(@NotNull @Min(30) @Max(1800) Integer voteSeconds) {}
