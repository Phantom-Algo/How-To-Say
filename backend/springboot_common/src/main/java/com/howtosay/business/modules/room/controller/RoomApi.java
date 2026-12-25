package com.howtosay.business.modules.room.controller;

import com.howtosay.business.modules.room.dto.req.*;
import com.howtosay.business.modules.room.dto.resp.*;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;
import java.security.Principal;

/** Implement this contract in the module's RestController. Principal.getName() is the JWT subject. */
@RequestMapping("/api/v1/rooms")
public interface RoomApi {
    @GetMapping("/{room_id}/members")
    MemberListResponse listMembers(Principal actor, @PathVariable("room_id") String roomId);

    @DeleteMapping("/{room_id}/members/{user_id}")
    RoomResponse removeMember(Principal actor, @PathVariable("room_id") String roomId,
                              @PathVariable("user_id") String userId);

    @PatchMapping("/{room_id}/notice")
    RoomResponse updateNotice(Principal actor, @PathVariable("room_id") String roomId,
                              @RequestBody NoticeRequest input);

    @DeleteMapping("/{room_id}/agent-history")
    RoomResponse clearAgentHistory(Principal actor, @PathVariable("room_id") String roomId);

    @PostMapping
    RoomResponse createRoom(Principal actor,
            @Valid @RequestBody GoalRequest input);

    @GetMapping
    DirectoryResponse myRooms(Principal actor);

    @PostMapping("/join")
    RoomResponse joinRoom(Principal actor,
            @Valid @RequestBody JoinRoomRequest input,
            jakarta.servlet.http.HttpServletRequest http);

    @GetMapping("/{room_id}")
    RoomResponse getRoom(Principal actor,
            @PathVariable("room_id") String roomId);

    @PatchMapping("/{room_id}")
    RoomResponse updateGoal(Principal actor,
            @PathVariable("room_id") String roomId,
            @Valid @RequestBody GoalRequest input);

    @PostMapping("/{room_id}/requests")
    JoinOutcomeResponse applyToRoom(Principal actor,
            @PathVariable("room_id") String roomId);

    @GetMapping("/{room_id}/requests")
    PendingListResponse listRequests(Principal actor,
            @PathVariable("room_id") String roomId);

    @PostMapping("/{room_id}/requests/{request_id}")
    RequestStatusResponse reviewRequest(Principal actor,
            @PathVariable("room_id") String roomId,
            @PathVariable("request_id") String requestId,
            @Valid @RequestBody ReviewRequest input);

    @PostMapping("/{room_id}/leave")
    DepartureResponse leaveRoom(Principal actor,
            @PathVariable("room_id") String roomId);

    @GetMapping("/{room_id}/events")
    FeedResponse listEvents(Principal actor,
            @PathVariable("room_id") String roomId,
            @RequestParam(defaultValue = "0") @Min(0) @Max(9007199254740991L) long after);
}
