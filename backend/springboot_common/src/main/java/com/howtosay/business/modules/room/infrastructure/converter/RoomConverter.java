package com.howtosay.business.modules.room.infrastructure.converter;

import com.howtosay.business.modules.room.domain.entity.JoinRequest;
import com.howtosay.business.modules.room.domain.entity.JoinedRoom;
import com.howtosay.business.modules.room.domain.entity.PendingApplicant;
import com.howtosay.business.modules.room.domain.entity.Room;
import com.howtosay.business.modules.room.domain.entity.RoomEvent;
import com.howtosay.business.modules.room.domain.entity.RoomMember;
import com.howtosay.business.modules.room.enums.EventKindEnum;
import com.howtosay.business.modules.room.enums.RequestStatusEnum;
import com.howtosay.business.modules.room.infrastructure.dataobject.DirectoryRoomDO;
import com.howtosay.business.modules.room.infrastructure.dataobject.JoinRequestDO;
import com.howtosay.business.modules.room.infrastructure.dataobject.PendingApplicantDO;
import com.howtosay.business.modules.room.infrastructure.dataobject.RoomDO;
import com.howtosay.business.modules.room.infrastructure.dataobject.RoomEventDO;
import com.howtosay.business.modules.room.infrastructure.dataobject.RoomMemberDO;
import com.howtosay.business.modules.round.enums.PhaseEnum;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

public final class RoomConverter {
    private RoomConverter() {}

    public static Room toDomain(RoomDO row) {
        if (row == null) return null;
        return new Room(row.roomId, row.ownerId, row.goal, row.code, fromDb(row.codeExpiresAt),
                row.currentRoundId, row.revision == null ? 0 : row.revision,
                row.lastEventSeq == null ? 0L : row.lastEventSeq, fromDb(row.dissolvedAt),
                row.agentSessionId, row.agentHeadJobId, row.notice, row.noticeRev);
    }

    public static RoomDO toDo(Room room) {
        var row = new RoomDO();
        row.roomId = room.roomId();
        row.ownerId = room.ownerId();
        row.goal = room.goal();
        row.notice = room.notice();
        row.noticeRev = room.noticeRev();
        row.code = room.code();
        row.codeExpiresAt = toDb(room.codeExpiresAt());
        row.currentRoundId = room.currentRoundId();
        row.agentSessionId = room.agentSessionId();
        row.agentHeadJobId = room.agentHeadJobId();
        row.revision = room.revision();
        row.lastEventSeq = room.lastEventSeq();
        row.dissolvedAt = toDb(room.dissolvedAt());
        return row;
    }

    public static RoomMember toDomain(RoomMemberDO row) {
        if (row == null) return null;
        return new RoomMember(row.roomId, row.userId,
                row.membershipEpoch == null ? 0L : row.membershipEpoch,
                row.joinedAfterSeq == null ? 0L : row.joinedAfterSeq, fromDb(row.leftAt));
    }

    public static RoomMemberDO toDo(RoomMember member) {
        var row = new RoomMemberDO();
        row.roomId = member.roomId();
        row.userId = member.userId();
        row.membershipEpoch = member.membershipEpoch();
        row.joinedAfterSeq = member.joinedAfterSeq();
        row.leftAt = toDb(member.leftAt());
        return row;
    }

    public static JoinRequest toDomain(JoinRequestDO row) {
        if (row == null) return null;
        return new JoinRequest(row.requestId, row.roomId, row.userId, fromDb(row.createdAt),
                RequestStatusEnum.valueOf(row.status));
    }

    public static JoinRequestDO toDo(JoinRequest request) {
        var row = new JoinRequestDO();
        row.requestId = request.requestId();
        row.roomId = request.roomId();
        row.userId = request.userId();
        row.createdAt = toDb(request.createdAt());
        row.status = request.status().name();
        return row;
    }

    public static JoinedRoom toDomain(DirectoryRoomDO row) {
        if (row == null) return null;
        return new JoinedRoom(row.roomId, row.goal, row.ownerId,
                row.phase == null || row.phase.isBlank() ? null : PhaseEnum.valueOf(row.phase),
                fromDb(row.createdAt), fromDb(row.lastMessageAt));
    }

    public static PendingApplicant toDomain(PendingApplicantDO row) {
        if (row == null) return null;
        return new PendingApplicant(row.requestId, row.username, fromDb(row.createdAt));
    }

    public static RoomEvent toDomain(RoomEventDO row) {
        if (row == null) return null;
        return new RoomEvent(row.seq, row.roundId, EventKindEnum.valueOf(row.kind), fromDb(row.createdAt),
                row.text, row.proposalJson, row.tallyJson);
    }

    public static RoomEventDO toDo(RoomEvent event) {
        var row = new RoomEventDO();
        row.seq = event.seq();
        row.roundId = event.roundId();
        row.kind = event.kind().name();
        row.createdAt = toDb(event.createdAt());
        row.text = event.text();
        row.proposalJson = event.proposalJson();
        row.tallyJson = event.tallyJson();
        return row;
    }

    public static Instant fromDb(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    public static LocalDateTime toDb(Instant value) {
        return value == null ? null : LocalDateTime.ofInstant(value, ZoneOffset.UTC);
    }
}
