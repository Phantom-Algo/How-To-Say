package com.howtosay.business.modules.round.domain.value;

import com.howtosay.business.modules.round.enums.PhaseEnum;
import java.time.Instant;

public record RoundInsert(String roundId, String roomId, int number, PhaseEnum phase, String goal, String configJson,
                          int promptRev, int noticeRev, int eligibleCount, Instant deadlineAt) {}
