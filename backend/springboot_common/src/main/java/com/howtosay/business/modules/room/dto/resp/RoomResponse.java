package com.howtosay.business.modules.room.dto.resp;

import com.howtosay.business.modules.room.enums.RoleEnum;
import com.howtosay.business.modules.round.dto.resp.RoundResponse;
import java.time.Instant;

public record RoomResponse(String roomId, String goal, String notice, String code, RoleEnum role, int memberCount,
                           Instant serverNow, int revision, RoundResponse current, Instant codeExpiresAt,
                           long lastEventSeq) {}
