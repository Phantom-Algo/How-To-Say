package com.howtosay.business.modules.room.dto.req;

import com.howtosay.business.common.utils.TextUtils;
import jakarta.validation.constraints.NotNull;

public record GoalRequest(@NotNull String goal) {
    public GoalRequest {
        goal = TextUtils.trim(goal);
    }
}
