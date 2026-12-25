package com.howtosay.business.modules.room.controller;

import com.howtosay.business.common.web.ClientAddress;
import com.howtosay.business.infrastructure.cache.AttemptLimiter;
import com.howtosay.business.modules.room.app.cmd.RoomCommandService;
import com.howtosay.business.modules.room.app.query.RoomQueryService;
import com.howtosay.business.modules.room.dto.cmd.RoomCommand;
import com.howtosay.business.modules.room.dto.query.RoomQuery;
import com.howtosay.business.modules.room.dto.req.GoalRequest;
import com.howtosay.business.modules.room.dto.req.JoinRoomRequest;
import com.howtosay.business.modules.room.dto.req.NoticeRequest;
import com.howtosay.business.modules.room.dto.req.ReviewRequest;
import com.howtosay.business.modules.room.dto.resp.DepartureResponse;
import com.howtosay.business.modules.room.dto.resp.DirectoryResponse;
import com.howtosay.business.modules.room.dto.resp.FeedResponse;
import com.howtosay.business.modules.room.dto.resp.JoinOutcomeResponse;
import com.howtosay.business.modules.room.dto.resp.MemberListResponse;
import com.howtosay.business.modules.room.dto.resp.PendingListResponse;
import com.howtosay.business.modules.room.dto.resp.RequestStatusResponse;
import com.howtosay.business.modules.room.dto.resp.RoomResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.security.Principal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static com.howtosay.business.modules.room.assembler.RoomResponseAssembler.*;

@RestController
@RequestMapping("/api/v1/rooms")
public record RoomController(RoomCommandService commands, RoomQueryService queries,
                             AttemptLimiter limiter) implements RoomApi {
    @Override
    public MemberListResponse listMembers(Principal actor, @PathVariable("room_id") String roomId) {
        return toMemberListResponse(queries.listMembers(new RoomQuery(actor.getName(), roomId)));
    }

    @Override
    public RoomResponse removeMember(Principal actor, @PathVariable("room_id") String roomId,
                                     @PathVariable("user_id") String userId) {
        commands.removeMember(new RoomCommand(actor.getName(), roomId), userId);
        return getRoom(actor, roomId);
    }

    @Override
    public RoomResponse updateNotice(Principal actor, @PathVariable("room_id") String roomId,
                                     @RequestBody NoticeRequest input) {
        commands.updateNotice(new RoomCommand(actor.getName(), roomId), input.notice());
        return getRoom(actor, roomId);
    }

    @Override
    public RoomResponse clearAgentHistory(Principal actor, @PathVariable("room_id") String roomId) {
        commands.clearAgentHistory(new RoomCommand(actor.getName(), roomId));
        return getRoom(actor, roomId);
    }

    @Override
    public RoomResponse createRoom(Principal actor, @Valid @RequestBody GoalRequest input) {
        String roomId = commands.createRoom(actor.getName(), input.goal());
        return toResponse(queries.getRoom(new RoomQuery(actor.getName(), roomId)));
    }

    @Override
    public DirectoryResponse myRooms(Principal actor) {
        return toDirectoryResponse(queries.myRooms(actor.getName()));
    }

    @Override
    public RoomResponse joinRoom(Principal actor, @Valid @RequestBody JoinRoomRequest input,
                                 HttpServletRequest http) {
        limiter.check("join", actor.getName(), ClientAddress.source(http));
        String roomId = commands.joinRoom(actor.getName(), input.code());
        return toResponse(queries.getRoom(new RoomQuery(actor.getName(), roomId)));
    }

    @Override
    public RoomResponse getRoom(Principal actor, @PathVariable("room_id") String roomId) {
        return toResponse(queries.getRoom(new RoomQuery(actor.getName(), roomId)));
    }

    @Override
    public RoomResponse updateGoal(Principal actor, @PathVariable("room_id") String roomId,
                                   @Valid @RequestBody GoalRequest input) {
        commands.updateGoal(new RoomCommand(actor.getName(), roomId), input.goal());
        return toResponse(queries.getRoom(new RoomQuery(actor.getName(), roomId)));
    }

    @Override
    public JoinOutcomeResponse applyToRoom(Principal actor, @PathVariable("room_id") String roomId) {
        var result = commands.applyToRoom(new RoomCommand(actor.getName(), roomId));
        if (result.isEmpty()) {
            return toJoinOutcomeJoined(queries.getRoom(new RoomQuery(actor.getName(), roomId)));
        }
        return toJoinOutcomePending(result.get());
    }

    @Override
    public PendingListResponse listRequests(Principal actor, @PathVariable("room_id") String roomId) {
        return toPendingListResponse(queries.listRequests(new RoomQuery(actor.getName(), roomId)));
    }

    @Override
    public RequestStatusResponse reviewRequest(Principal actor, @PathVariable("room_id") String roomId,
                                               @PathVariable("request_id") String requestId,
                                               @Valid @RequestBody ReviewRequest input) {
        return toRequestStatus(commands.reviewRequest(new RoomCommand(actor.getName(), roomId),
                requestId, input.action()));
    }

    @Override
    public DepartureResponse leaveRoom(Principal actor, @PathVariable("room_id") String roomId) {
        return toDepartureResponse(commands.leaveRoom(new RoomCommand(actor.getName(), roomId)));
    }

    @Override
    public FeedResponse listEvents(Principal actor, @PathVariable("room_id") String roomId,
                                   @RequestParam(defaultValue = "0") @Min(0) @Max(9007199254740991L) long after) {
        return toFeedResponse(queries.listEvents(new RoomQuery(actor.getName(), roomId), after));
    }
}
