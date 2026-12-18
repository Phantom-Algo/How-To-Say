package com.howtosay.business.modules.room.dto.req;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record JoinRoomRequest(@NotNull @Pattern(regexp = "[0-9]{6}") String code) {}
