package com.howtosay.business.modules.room.dto.resp;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record JoinOutcomeResponse(String state, RoomResponse room, RequestStatusResponse application) {
    public JoinOutcomeResponse {
        if (!("JOINED".equals(state) && room != null && application == null)
                && !("PENDING".equals(state) && application != null && room == null)) {
            throw new IllegalArgumentException("invalid join outcome");
        }
    }
}
