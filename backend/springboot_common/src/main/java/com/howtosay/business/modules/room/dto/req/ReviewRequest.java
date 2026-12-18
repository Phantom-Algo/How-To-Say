package com.howtosay.business.modules.room.dto.req;

import com.howtosay.business.modules.room.enums.ReviewEnum;
import jakarta.validation.constraints.NotNull;

public record ReviewRequest(@NotNull ReviewEnum action) {}
