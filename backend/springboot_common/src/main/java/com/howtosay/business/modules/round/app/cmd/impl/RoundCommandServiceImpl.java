package com.howtosay.business.modules.round.app.cmd.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.howtosay.business.common.error.BusinessException;
import com.howtosay.business.common.error.ErrorCodeEnum;
import com.howtosay.business.common.utils.IdUtils;
import com.howtosay.business.infrastructure.db.DatabaseClock;
import com.howtosay.business.modules.decision.domain.repository.DecisionJobPort;
import com.howtosay.business.modules.room.domain.entity.Room;
import com.howtosay.business.modules.room.domain.entity.RoomEvent;
import com.howtosay.business.modules.room.domain.entity.RoomMember;
import com.howtosay.business.modules.room.domain.repository.RoomEventRepository;
import com.howtosay.business.modules.room.domain.repository.RoomMemberRepository;
import com.howtosay.business.modules.room.domain.repository.RoomRepository;
import com.howtosay.business.modules.room.domain.value.RoomPolicy;
import com.howtosay.business.modules.room.enums.EventKindEnum;
import com.howtosay.business.modules.round.app.cmd.RoundCommandService;
import com.howtosay.business.modules.round.domain.repository.AnswerRepository;
import com.howtosay.business.modules.round.domain.repository.AnswerReuseRepository;
import com.howtosay.business.modules.round.domain.repository.RoundRosterRepository;
import com.howtosay.business.modules.round.domain.repository.RoundWorkRepository;
import com.howtosay.business.modules.round.domain.value.Questionnaire;
import com.howtosay.business.modules.round.domain.value.RoundInsert;
import com.howtosay.business.modules.round.domain.value.RoundMemberRecord;
import com.howtosay.business.modules.round.domain.value.RoundSnapshot;
import com.howtosay.business.modules.round.dto.cmd.RoundCommand;
import com.howtosay.business.modules.round.dto.cmd.StartRoundCommand;
import com.howtosay.business.modules.round.enums.ChoiceEnum;
import com.howtosay.business.modules.round.enums.PhaseEnum;
import com.howtosay.business.modules.round.infrastructure.converter.RoundConverter;
import com.howtosay.business.modules.round.infrastructure.security.AnswerReuseCipher;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class RoundCommandServiceImpl implements RoundCommandService {
    private final RoomRepository rooms;
    private final RoomMemberRepository members;
    private final RoomEventRepository events;
    private final RoundWorkRepository roundWork;
    private final RoundRosterRepository roster;
    private final AnswerRepository answers;
    private final AnswerReuseRepository answerReuse;
    private final DecisionJobPort decisionJobs;
    private final AnswerReuseCipher reuseCipher;
    private final RoundConverter roundConverter;
    private final DatabaseClock clock;
    private final ObjectMapper json;
    private final TransactionTemplate submissions;

    public RoundCommandServiceImpl(RoomRepository rooms, RoomMemberRepository members,
                                   RoomEventRepository events, RoundWorkRepository roundWork,
                                   RoundRosterRepository roster, AnswerRepository answers,
                                   AnswerReuseRepository answerReuse, DecisionJobPort decisionJobs,
                                   AnswerReuseCipher reuseCipher, RoundConverter roundConverter,
                                   DatabaseClock clock, ObjectMapper json,
                                   PlatformTransactionManager transactionManager) {
        this.rooms = rooms;
        this.members = members;
        this.events = events;
        this.roundWork = roundWork;
        this.roster = roster;
        this.answers = answers;
        this.answerReuse = answerReuse;
        this.decisionJobs = decisionJobs;
        this.reuseCipher = reuseCipher;
        this.roundConverter = roundConverter;
        this.clock = clock;
        this.json = json;
        this.submissions = new TransactionTemplate(transactionManager);
    }

    @Override
    @Transactional
    public void startRound(StartRoundCommand command) {
        Room room = lockRoom(command.roomId());
        if (!command.userId().equals(room.ownerId())) {
            throw new BusinessException(ErrorCodeEnum.FORBIDDEN);
        }
        String previousRoundId = command.previousRoundId();
        if (previousRoundId == null) {
            if (room.currentRoundId() != null) throw new BusinessException(ErrorCodeEnum.STALE_ROUND);
        } else if (!previousRoundId.equals(room.currentRoundId())) {
            throw new BusinessException(ErrorCodeEnum.STALE_ROUND);
        }
        if (!command.expectedGoal().equals(room.goal())) {
            throw new BusinessException(ErrorCodeEnum.GOAL_CHANGED);
        }
        RoundSnapshot previous = null;
        if (previousRoundId != null) {
            previous = roundWork.lockById(room.roomId(), previousRoundId)
                    .orElseThrow(() -> new BusinessException(ErrorCodeEnum.STALE_ROUND));
            if (!previous.phase().allowsNextRound()) {
                throw new BusinessException(ErrorCodeEnum.BAD_PHASE);
            }
        }
        int memberCount = members.countActive(room.roomId());
        if (memberCount < RoomPolicy.MIN_ROUND_MEMBERS) {
            throw new BusinessException(ErrorCodeEnum.TOO_FEW_MEMBERS);
        }
        if (memberCount > RoomPolicy.MAX_MEMBERS) {
            throw new BusinessException(ErrorCodeEnum.INTERNAL);
        }
        String prompt = command.prompt();
        String notice = command.notice();
        int promptRev = promptRev(previous, prompt);
        int noticeRev = noticeRev(previous, notice);
        String roundId = IdUtils.newId();
        int number = previous == null ? 1 : previous.number() + 1;
        Instant now = clock.now();
        String configJson = roundConverter.writeConfig(prompt, notice, command.questionnaire(), command.collectSeconds());
        roundWork.insert(new RoundInsert(roundId, room.roomId(), number, room.goal(), configJson,
                promptRev, noticeRev, memberCount, now.plusSeconds(command.collectSeconds())));
        roster.freeze(roundId, room.roomId());
        rooms.activateRound(room.roomId(), roundId);

        String promptText = promptEventText(previous, prompt);
        if (promptText != null) appendEvent(room.roomId(), roundId, EventKindEnum.PROMPT, promptText, now);
        String noticeText = noticeEventText(previous, notice);
        if (noticeText != null) appendEvent(room.roomId(), roundId, EventKindEnum.NOTICE, noticeText, now);
        appendEvent(room.roomId(), roundId, EventKindEnum.COLLECTING,
                "第 " + number + " 轮开始收集意见 · " + room.goal(), now);
    }

    @Override
    public void submitAnswer(RoundCommand command, List<Questionnaire.Entry> entries) {
        SubmitOutcome outcome = submissions.execute(status -> submitAnswerTx(command, entries));
        if (outcome == SubmitOutcome.LATE) {
            throw new BusinessException(ErrorCodeEnum.DEADLINE_PASSED);
        }
    }

    private SubmitOutcome submitAnswerTx(RoundCommand command, List<Questionnaire.Entry> entries) {
        Room room = lockRoom(command.roomId());
        if (!command.roundId().equals(room.currentRoundId())) {
            throw new BusinessException(ErrorCodeEnum.STALE_ROUND);
        }
        RoundSnapshot round = roundWork.lockById(room.roomId(), command.roundId())
                .orElseThrow(() -> new BusinessException(ErrorCodeEnum.NOT_FOUND));
        if (round.phase() != PhaseEnum.COLLECTING) {
            throw new BusinessException(ErrorCodeEnum.BAD_PHASE);
        }
        Instant now = clock.now();
        if (round.deadlineAt() == null || !now.isBefore(round.deadlineAt())) {
            closeCollection(room, round, now);
            return SubmitOutcome.LATE;
        }
        RoomMember member = members.find(room.roomId(), command.userId())
                .filter(found -> found.leftAt() == null)
                .orElseThrow(() -> new BusinessException(ErrorCodeEnum.FORBIDDEN));
        RoundMemberRecord state = roster.findMember(round.roundId(), command.userId())
                .orElseThrow(() -> new BusinessException(ErrorCodeEnum.NOT_ELIGIBLE));
        if (state.membershipEpoch() != member.membershipEpoch()) {
            throw new BusinessException(ErrorCodeEnum.NOT_ELIGIBLE);
        }
        if (state.submitted()) {
            throw new BusinessException(ErrorCodeEnum.ALREADY_SUBMITTED);
        }
        round.questionnaire().validateAnswer(entries);
        if (!roster.markSubmitted(round.roundId(), command.userId(), member.membershipEpoch())) {
            throw new BusinessException(ErrorCodeEnum.ALREADY_SUBMITTED);
        }
        String entriesJson = toJson(entries);
        answers.insert(IdUtils.newId(), round.roundId(), entriesJson);

        Map<String, String> byKey = new LinkedHashMap<>();
        for (Questionnaire.Entry entry : entries) byKey.put(entry.key(), entry.text());
        Map<String, String> byTitle = new LinkedHashMap<>();
        for (Questionnaire.Section section : round.questionnaire().sections()) {
            byTitle.put(section.title(), byKey.get(section.key()));
        }
        byte[] sealed = reuseCipher.encrypt(
                new AnswerReuseCipher.Scope(room.roomId(), command.userId(), member.membershipEpoch(),
                        round.roundId()),
                toJsonBytes(byTitle));
        answerReuse.insert(room.roomId(), command.userId(), member.membershipEpoch(), round.roundId(), sealed);
        answerReuse.deletePreviousForUser(room.roomId(), command.userId(), member.membershipEpoch(),
                round.roundId());
        return SubmitOutcome.OK;
    }

    @Override
    @Transactional
    public void endCollection(RoundCommand command) {
        Room room = lockRoom(command.roomId());
        if (!command.userId().equals(room.ownerId())) {
            throw new BusinessException(ErrorCodeEnum.FORBIDDEN);
        }
        if (!command.roundId().equals(room.currentRoundId())) {
            throw new BusinessException(ErrorCodeEnum.STALE_ROUND);
        }
        RoundSnapshot round = roundWork.lockById(room.roomId(), command.roundId())
                .orElseThrow(() -> new BusinessException(ErrorCodeEnum.NOT_FOUND));
        if (round.phase() != PhaseEnum.COLLECTING) {
            throw new BusinessException(ErrorCodeEnum.BAD_PHASE);
        }
        closeCollection(room, round, clock.now());
    }

    @Override
    @Transactional
    public void closeIfDue(String roomId, String roundId) {
        Optional<Room> found = rooms.lockById(roomId);
        if (found.isEmpty()) return;
        Room room = found.get();
        if (room.dissolvedAt() != null || !roundId.equals(room.currentRoundId())) return;
        Optional<RoundSnapshot> roundFound = roundWork.lockById(roomId, roundId);
        if (roundFound.isEmpty()) return;
        RoundSnapshot round = roundFound.get();
        if (round.phase() != PhaseEnum.COLLECTING) return;
        Instant now = clock.now();
        if (round.deadlineAt() != null && now.isBefore(round.deadlineAt())) return;
        closeCollection(room, round, now);
    }

    private void closeCollection(Room room, RoundSnapshot round, Instant now) {
        int submitted = roster.countSubmitted(round.roundId());
        if (submitted == 0) {
            roundWork.updatePhase(round.roundId(), PhaseEnum.EMPTY);
            appendEvent(room.roomId(), round.roundId(), EventKindEnum.EMPTY, "本轮无人提交", now);
            answerReuse.deletePreviousForRoom(room.roomId(), round.roundId());
            rooms.bumpRevision(room.roomId());
            return;
        }
        String jobId = decisionJobs.enqueueInitial(round.roundId());
        roundWork.updateClosed(round.roundId(), PhaseEnum.DECIDING, now, jobId);
        appendEvent(room.roomId(), round.roundId(), EventKindEnum.DECIDING, "正在整理大家的意见", now);
        answerReuse.deletePreviousForRoom(room.roomId(), round.roundId());
        rooms.bumpRevision(room.roomId());
    }

    private void appendEvent(String roomId, String roundId, EventKindEnum kind, String text, Instant now) {
        long seq = events.nextSequence(roomId);
        events.insert(roomId, new RoomEvent(seq, roundId, kind, now, text, null, null));
    }

    private Room lockRoom(String roomId) {
        Room room = rooms.lockById(roomId)
                .orElseThrow(() -> new BusinessException(ErrorCodeEnum.NOT_FOUND));
        if (room.dissolvedAt() != null) throw new BusinessException(ErrorCodeEnum.DISSOLVED);
        return room;
    }

    private static int promptRev(RoundSnapshot previous, String prompt) {
        if (previous == null) return prompt.isEmpty() ? 0 : 1;
        return prompt.equals(previous.prompt()) ? previous.promptRev() : previous.promptRev() + 1;
    }

    private static int noticeRev(RoundSnapshot previous, String notice) {
        if (previous == null) return notice.isEmpty() ? 0 : 1;
        return notice.equals(previous.notice()) ? previous.noticeRev() : previous.noticeRev() + 1;
    }

    private static String promptEventText(RoundSnapshot previous, String prompt) {
        if (previous == null) return prompt.isEmpty() ? null : "群主设置了公开提示词：" + prompt;
        if (prompt.equals(previous.prompt())) return null;
        return prompt.isEmpty() ? "群主已清空公开提示词" : "群主更新了公开提示词：" + prompt;
    }

    private static String noticeEventText(RoundSnapshot previous, String notice) {
        if (previous == null) return notice.isEmpty() ? null : "群主设置了公告：" + notice;
        if (notice.equals(previous.notice())) return null;
        return notice.isEmpty() ? "群主已清空公告" : "群主更新了公告：" + notice;
    }

    private String toJson(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("json serialization failed", error);
        }
    }

    private byte[] toJsonBytes(Object value) {
        try {
            return json.writeValueAsBytes(value);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("json serialization failed", error);
        }
    }

    private enum SubmitOutcome { OK, LATE }

    @Override
    public void retryDecision(RoundCommand command) {
        throw new UnsupportedOperationException("D7 not implemented yet");
    }

    @Override
    public void startVote(RoundCommand command, int voteSeconds) {
        throw new UnsupportedOperationException("D6 not implemented yet");
    }

    @Override
    public void castVote(RoundCommand command, ChoiceEnum choice) {
        throw new UnsupportedOperationException("D6 not implemented yet");
    }

    @Override
    public void endVote(RoundCommand command) {
        throw new UnsupportedOperationException("D6 not implemented yet");
    }
}
