package com.howtosay.business.modules.room.domain.entity;

import com.howtosay.business.modules.round.enums.PhaseEnum;

public record JoinedRoom(String roomId, String goal, String ownerId, PhaseEnum phase) {}
