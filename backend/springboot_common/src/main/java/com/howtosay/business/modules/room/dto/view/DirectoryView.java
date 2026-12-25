package com.howtosay.business.modules.room.dto.view;

import com.howtosay.business.modules.room.enums.RequestStatusEnum;
import com.howtosay.business.modules.room.enums.RoleEnum;
import com.howtosay.business.modules.round.enums.PhaseEnum;
import java.time.Instant;
import java.util.List;

public record DirectoryView(List<Room> rooms, List<Application> applications) {
    public record Room(String roomId, String goal, RoleEnum role, PhaseEnum phase,
                       Instant createdAt, Instant lastMessageAt) {}
    public record Application(String roomId, String requestId, RequestStatusEnum status) {}
}
