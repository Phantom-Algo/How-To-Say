package com.howtosay.business.modules.room.dto.view;

import com.howtosay.business.modules.decision.domain.value.Proposal;
import com.howtosay.business.modules.room.enums.EventKindEnum;
import com.howtosay.business.modules.round.domain.value.Tally;
import java.time.Instant;
import java.util.List;

public record FeedView(List<Event> items, long nextAfter, boolean hasMore) {
    public record Event(long seq, String roundId, EventKindEnum kind, Instant createdAt,
                        String text, Proposal proposal, Tally tally) {}
}
