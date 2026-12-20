package com.howtosay.business.modules.round.domain.value;

import java.time.Instant;

public record RoundInsert(String roundId, String roomId, int number, String goal, String configJson,
                          int promptRev, int noticeRev, int eligibleCount, Instant deadlineAt) {}
