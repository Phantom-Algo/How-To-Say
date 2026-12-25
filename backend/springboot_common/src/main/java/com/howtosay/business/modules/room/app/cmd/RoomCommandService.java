package com.howtosay.business.modules.room.app.cmd;

import com.howtosay.business.modules.room.dto.cmd.RoomCommand;
import com.howtosay.business.modules.room.dto.result.ApplicationResult;
import com.howtosay.business.modules.room.enums.DepartureEnum;
import com.howtosay.business.modules.room.enums.ReviewEnum;
import java.util.Optional;

public interface RoomCommandService {
    String createRoom(String userId, String goal);
    String joinRoom(String userId, String code);
    void clearAgentHistory(RoomCommand command);
    void updateNotice(RoomCommand command, String notice);
    void removeMember(RoomCommand command, String userId);
    void updateGoal(RoomCommand command, String goal);
    /** Empty if already joined. */
    Optional<ApplicationResult> applyToRoom(RoomCommand command);
    ApplicationResult reviewRequest(RoomCommand command, String requestId, ReviewEnum action);
    DepartureEnum leaveRoom(RoomCommand command);
}
