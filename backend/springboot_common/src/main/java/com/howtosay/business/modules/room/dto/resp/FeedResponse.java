package com.howtosay.business.modules.room.dto.resp;

import com.howtosay.business.modules.decision.dto.resp.ProposalResponse;
import com.howtosay.business.modules.room.enums.EventKindEnum;
import com.howtosay.business.modules.round.dto.resp.TallyResponse;
import java.time.Instant;
import java.util.List;

public record FeedResponse(List<Event> items, long nextAfter, boolean hasMore) {
    public record Event(long seq, String roundId, EventKindEnum kind, Instant createdAt,
                        String text, ProposalResponse proposal, TallyResponse tally) {}
}
