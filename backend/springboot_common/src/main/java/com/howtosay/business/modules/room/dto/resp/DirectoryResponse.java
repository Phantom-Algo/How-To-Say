package com.howtosay.business.modules.room.dto.resp;

import com.howtosay.business.modules.room.enums.RoleEnum;
import com.howtosay.business.modules.round.enums.PhaseEnum;
import java.time.Instant;
import java.util.List;

public record DirectoryResponse(List<Summary> rooms, List<RequestStatusResponse> applications) {
    public record Summary(String roomId, String goal, RoleEnum role, PhaseEnum phase,
                          Instant createdAt, Instant lastMessageAt) {}
}
