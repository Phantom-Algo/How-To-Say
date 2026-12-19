package com.howtosay.business.modules.round.infrastructure.repository;

import com.howtosay.business.modules.round.domain.repository.RoundDeadlinePort;
import com.howtosay.business.modules.round.domain.value.DueRound;
import com.howtosay.business.modules.round.infrastructure.mapper.RoundReadMapper;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.stereotype.Repository;

@Repository
public class RoundDeadlinePortImpl implements RoundDeadlinePort {
    private final RoundReadMapper rounds;

    public RoundDeadlinePortImpl(RoundReadMapper rounds) {
        this.rounds = rounds;
    }

    @Override
    public List<DueRound> findDue(Instant now) {
        return rounds.selectDue(LocalDateTime.ofInstant(now, ZoneOffset.UTC)).stream()
                .map(row -> new DueRound(row.roomId, row.id)).toList();
    }
}
