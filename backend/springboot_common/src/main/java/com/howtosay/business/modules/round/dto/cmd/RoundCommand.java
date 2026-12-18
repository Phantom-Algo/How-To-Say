package com.howtosay.business.modules.round.dto.cmd;

/** The actor comes from the verified JWT, never the request body. */
public record RoundCommand(String userId, String roomId, String roundId) {}
