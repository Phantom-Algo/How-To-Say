package com.howtosay.business.modules.round.controller;

import com.howtosay.business.modules.room.app.query.RoomQueryService;
import com.howtosay.business.modules.room.dto.query.RoomQuery;
import com.howtosay.business.modules.room.dto.resp.RoomResponse;
import com.howtosay.business.modules.round.app.cmd.RoundCommandService;
import com.howtosay.business.modules.round.assembler.RoundCommandAssembler;
import com.howtosay.business.modules.round.dto.cmd.RoundCommand;
import com.howtosay.business.modules.round.dto.req.AnswerRequest;
import com.howtosay.business.modules.round.dto.req.StartRoundRequest;
import jakarta.validation.Valid;
import java.security.Principal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static com.howtosay.business.modules.room.assembler.RoomResponseAssembler.toResponse;

@RestController
@RequestMapping("/api/v1/rooms/{room_id}/rounds")
public record RoundController(RoundCommandService commands, RoomQueryService roomQueries) {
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

    private RoomResponse room(Principal actor, String roomId) {
        return toResponse(roomQueries.getRoom(new RoomQuery(actor.getName(), roomId)));
    }
}
