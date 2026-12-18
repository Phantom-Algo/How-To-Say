package com.howtosay.business.modules.round.dto.req;

import com.howtosay.business.modules.round.enums.ChoiceEnum;
import jakarta.validation.constraints.NotNull;

public record BallotRequest(@NotNull ChoiceEnum choice) {
    @Override public String toString() { return "BallotRequest[redacted]"; }
}
