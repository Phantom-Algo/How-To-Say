package com.howtosay.business.modules.round.app.query.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.howtosay.business.common.error.BusinessException;
import com.howtosay.business.common.error.ErrorCodeEnum;
import com.howtosay.business.infrastructure.db.DatabaseClock;
import com.howtosay.business.modules.room.domain.entity.Room;
import com.howtosay.business.modules.room.domain.entity.RoomMember;
import com.howtosay.business.modules.room.domain.repository.RoomMemberRepository;
import com.howtosay.business.modules.room.domain.repository.RoomRepository;
import com.howtosay.business.modules.round.app.query.RoundQueryService;
import com.howtosay.business.modules.round.domain.repository.AnswerReuseRepository;
import com.howtosay.business.modules.round.domain.repository.RoundReadPort;
import com.howtosay.business.modules.round.domain.value.Questionnaire;
import com.howtosay.business.modules.round.domain.value.RoundMemberRecord;
import com.howtosay.business.modules.round.domain.value.RoundSnapshot;
import com.howtosay.business.modules.round.dto.query.PreviousAnswerQuery;
import com.howtosay.business.modules.round.dto.view.PreviousAnswerView;
import com.howtosay.business.modules.round.enums.PhaseEnum;
import com.howtosay.business.modules.round.infrastructure.security.AnswerReuseCipher;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RoundQueryServiceImpl implements RoundQueryService {
    private final RoomRepository rooms;
    private final RoomMemberRepository members;
    private final RoundReadPort roundReads;
    private final AnswerReuseRepository answerReuse;
    private final AnswerReuseCipher cipher;
    private final DatabaseClock clock;
    private final ObjectMapper json;

    public RoundQueryServiceImpl(RoomRepository rooms, RoomMemberRepository members,
                                 RoundReadPort roundReads, AnswerReuseRepository answerReuse,
                                 AnswerReuseCipher cipher, DatabaseClock clock, ObjectMapper json) {
        this.rooms = rooms;
        this.members = members;
        this.roundReads = roundReads;
        this.answerReuse = answerReuse;
        this.cipher = cipher;
        this.clock = clock;
        this.json = json;
    }

    @Override
    @Transactional(readOnly = true)
    public PreviousAnswerView previousAnswer(PreviousAnswerQuery query) {
        Room room = rooms.findById(query.roomId())
                .orElseThrow(() -> new BusinessException(ErrorCodeEnum.NOT_FOUND));
        if (room.dissolvedAt() != null) {
            throw new BusinessException(ErrorCodeEnum.DISSOLVED);
        }
        if (room.currentRoundId() == null || !query.roundId().equals(room.currentRoundId())) {
            throw new BusinessException(ErrorCodeEnum.STALE_ROUND);
        }
        RoomMember member = members.find(room.roomId(), query.userId())
                .filter(found -> found.leftAt() == null)
                .orElseThrow(() -> new BusinessException(ErrorCodeEnum.FORBIDDEN));
        RoundSnapshot current = roundReads.findById(query.roundId())
                .orElseThrow(() -> new BusinessException(ErrorCodeEnum.NOT_FOUND));
        if (current.phase() != PhaseEnum.COLLECTING) {
            throw new BusinessException(ErrorCodeEnum.BAD_PHASE);
        }
        Instant now = clock.now();
        if (current.deadlineAt() == null || !now.isBefore(current.deadlineAt())) {
            throw new BusinessException(ErrorCodeEnum.DEADLINE_PASSED);
        }
        RoundMemberRecord state = roundReads.findMember(query.roundId(), query.userId())
                .filter(found -> found.membershipEpoch() == member.membershipEpoch())
                .orElseThrow(() -> new BusinessException(ErrorCodeEnum.NOT_ELIGIBLE));
        if (state.submitted()) {
            throw new BusinessException(ErrorCodeEnum.ALREADY_SUBMITTED);
        }
        if (current.number() <= 1) {
            return new PreviousAnswerView(null, List.of());
        }
        RoundSnapshot previous = roundReads.findPreviousQuestionnaire(room.roomId(), current.number())
                .orElse(null);
        if (previous == null) {
            return new PreviousAnswerView(null, List.of());
        }
        byte[] sealed = answerReuse.findCiphertext(room.roomId(), query.userId(),
                member.membershipEpoch(), previous.roundId()).orElse(null);
        if (sealed == null) {
            return new PreviousAnswerView(null, List.of());
        }
        Map<String, String> byTitle = decrypt(room, query.userId(), member.membershipEpoch(),
                previous.roundId(), sealed);
        List<Questionnaire.Entry> matched = current.questionnaire().matchPrevious(byTitle);
        if (matched.isEmpty()) {
            return new PreviousAnswerView(null, List.of());
        }
        return new PreviousAnswerView(previous.roundId(), matched);
    }

    private Map<String, String> decrypt(Room room, String userId, long membershipEpoch,
                                        String sourceRoundId, byte[] sealed) {
        try {
            byte[] plain = cipher.decrypt(
                    new AnswerReuseCipher.Scope(room.roomId(), userId, membershipEpoch, sourceRoundId), sealed);
            return json.readValue(plain, new TypeReference<Map<String, String>>() {});
        } catch (IllegalStateException | IOException error) {
            throw new IllegalStateException("invalid previous answer copy", error);
        }
    }
}
