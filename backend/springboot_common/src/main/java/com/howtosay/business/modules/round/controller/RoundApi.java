package com.howtosay.business.modules.round.controller;

import com.howtosay.business.modules.round.dto.req.*;
import com.howtosay.business.modules.round.dto.resp.*;
import com.howtosay.business.modules.room.dto.resp.RoomResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;
import java.security.Principal;

/** Implement this contract in the module's RestController. Principal.getName() is the JWT subject. */
@RequestMapping("/api/v1/rooms/{room_id}/rounds")
public interface RoundApi {
    @PostMapping("/direct")
    RoomResponse startDirect(Principal actor, @PathVariable("room_id") String roomId,
                             @Valid @RequestBody StartDirectRequest input);

    @PostMapping
    RoomResponse startRound(Principal actor,
            @PathVariable("room_id") String roomId,
            @Valid @RequestBody StartRoundRequest input);

    @PostMapping("/{round_id}/answers")
    RoomResponse submitAnswer(Principal actor,
            @PathVariable("room_id") String roomId,
            @PathVariable("round_id") String roundId,
            @Valid @RequestBody AnswerRequest input);

    @PostMapping("/{round_id}/end-collection")
    RoomResponse endCollection(Principal actor,
            @PathVariable("room_id") String roomId,
            @PathVariable("round_id") String roundId);

    @PostMapping("/{round_id}/retry")
    RoomResponse retryDecision(Principal actor,
            @PathVariable("room_id") String roomId,
            @PathVariable("round_id") String roundId);

    @PostMapping("/{round_id}/vote")
    RoomResponse startVote(Principal actor,
            @PathVariable("room_id") String roomId,
            @PathVariable("round_id") String roundId,
            @Valid @RequestBody StartVoteRequest input);

    @PostMapping("/{round_id}/ballots")
    RoomResponse castVote(Principal actor,
            @PathVariable("room_id") String roomId,
            @PathVariable("round_id") String roundId,
            @Valid @RequestBody BallotRequest input);

    @PostMapping("/{round_id}/end-vote")
    RoomResponse endVote(Principal actor,
            @PathVariable("room_id") String roomId,
            @PathVariable("round_id") String roundId);

    @GetMapping("/{round_id}/previous-answer")
    PreviousAnswerResponse previousAnswer(Principal actor,
            @PathVariable("room_id") String roomId,
            @PathVariable("round_id") String roundId);
}
