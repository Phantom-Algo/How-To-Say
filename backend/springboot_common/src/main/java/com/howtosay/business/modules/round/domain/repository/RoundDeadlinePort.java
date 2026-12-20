package com.howtosay.business.modules.round.domain.repository;

import com.howtosay.business.modules.round.domain.value.DueRound;
import java.time.Instant;
import java.util.List;

public interface RoundDeadlinePort {
    List<DueRound> findDue(Instant now);
}
