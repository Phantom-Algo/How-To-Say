package com.howtosay.business.modules.round.controller;

import com.howtosay.business.modules.room.app.query.RoomQueryService;
import com.howtosay.business.modules.room.dto.query.RoomQuery;
import com.howtosay.business.modules.room.dto.resp.RoomResponse;
import com.howtosay.business.modules.round.app.cmd.RoundCommandService;
import com.howtosay.business.modules.round.app.query.RoundQueryService;
import com.howtosay.business.modules.round.assembler.RoundCommandAssembler;
import com.howtosay.business.modules.round.dto.cmd.RoundCommand;
import com.howtosay.business.modules.round.dto.query.PreviousAnswerQuery;
import com.howtosay.business.modules.round.dto.req.AnswerRequest;
import com.howtosay.business.modules.round.dto.req.BallotRequest;
import com.howtosay.business.modules.round.dto.req.StartRoundRequest;
import com.howtosay.business.modules.round.dto.req.StartVoteRequest;
import com.howtosay.business.modules.round.dto.resp.PreviousAnswerResponse;
import com.howtosay.business.modules.round.dto.req.StartDirectRequest;
import jakarta.validation.Valid;
import java.security.Principal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static com.howtosay.business.modules.room.assembler.RoomResponseAssembler.toResponse;

@RestController
@RequestMapping("/api/v1/rooms/{room_id}/rounds")
public record RoundController(RoundCommandService commands, RoundQueryService roundQueries,
                              RoomQueryService roomQueries) implements RoundApi {
    @Override
    @PostMapping("/direct")
    public RoomResponse startDirect(Principal actor, @PathVariable("room_id") String roomId,
                                    @Valid @RequestBody StartDirectRequest input) {
        commands.startRound(RoundCommandAssembler.direct(actor.getName(), roomId, input));
        return room(actor, roomId);
    }

    @PostMapping
    public RoomResponse startRound(Principal actor, @PathVariable("room_id") String roomId,
                                   @Valid @RequestBody StartRoundRequest input) {
        commands.startRound(RoundCommandAssembler.start(actor.getName(), roomId, input));
        return room(actor, roomId);
    }

    @PostMapping("/{round_id}/answers")
    public RoomResponse submitAnswer(Principal actor, @PathVariable("room_id") String roomId,
                                     @PathVariable("round_id") String roundId,
                                     @Valid @RequestBody AnswerRequest input) {
        commands.submitAnswer(new RoundCommand(actor.getName(), roomId, roundId),
                RoundCommandAssembler.entries(input));
        return room(actor, roomId);
    }

    @PostMapping("/{round_id}/end-collection")
    public RoomResponse endCollection(Principal actor, @PathVariable("room_id") String roomId,
                                      @PathVariable("round_id") String roundId) {
        commands.endCollection(new RoundCommand(actor.getName(), roomId, roundId));
        return room(actor, roomId);
    }

    @Override
    @PostMapping("/{round_id}/retry")
    public RoomResponse retryDecision(Principal actor, @PathVariable("room_id") String roomId,
                                      @PathVariable("round_id") String roundId) {
        commands.retryDecision(new RoundCommand(actor.getName(), roomId, roundId));
        return room(actor, roomId);
    }

    @GetMapping("/{round_id}/previous-answer")
    public PreviousAnswerResponse previousAnswer(Principal actor, @PathVariable("room_id") String roomId,
                                                 @PathVariable("round_id") String roundId) {
        var view = roundQueries.previousAnswer(new PreviousAnswerQuery(actor.getName(), roomId, roundId));
        return new PreviousAnswerResponse(view.sourceRoundId(), view.entries().stream()
                .map(entry -> new PreviousAnswerResponse.Entry(entry.key(), entry.text())).toList());
    }

    @PostMapping("/{round_id}/vote")
    public RoomResponse startVote(Principal actor, @PathVariable("room_id") String roomId,
                                  @PathVariable("round_id") String roundId,
                                  @Valid @RequestBody StartVoteRequest input) {
        commands.startVote(new RoundCommand(actor.getName(), roomId, roundId), input.voteSeconds());
        return room(actor, roomId);
    }

    @PostMapping("/{round_id}/ballots")
    public RoomResponse castVote(Principal actor, @PathVariable("room_id") String roomId,
                                 @PathVariable("round_id") String roundId,
                                 @Valid @RequestBody BallotRequest input) {
        commands.castVote(new RoundCommand(actor.getName(), roomId, roundId), input.choice());
        return room(actor, roomId);
    }

    @PostMapping("/{round_id}/end-vote")
    public RoomResponse endVote(Principal actor, @PathVariable("room_id") String roomId,
                                @PathVariable("round_id") String roundId) {
        commands.endVote(new RoundCommand(actor.getName(), roomId, roundId));
        return room(actor, roomId);
    }

    private RoomResponse room(Principal actor, String roomId) {
        return toResponse(roomQueries.getRoom(new RoomQuery(actor.getName(), roomId)));
    }
}
