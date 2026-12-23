package com.howtosay.business.modules.decision.app.cmd.impl;

import com.howtosay.business.common.error.BusinessException;
import com.howtosay.business.common.utils.IdUtils;
import com.howtosay.business.modules.decision.enums.ModeEnum;
import com.howtosay.business.infrastructure.db.DatabaseClock;
import com.howtosay.business.modules.decision.app.cmd.DecisionJobService;
import com.howtosay.business.modules.decision.domain.repository.DecisionJobRepository;
import com.howtosay.business.modules.decision.domain.value.DecisionInput;
import com.howtosay.business.modules.decision.domain.value.DecisionJobRecord;
import com.howtosay.business.modules.decision.domain.value.Proposal;
import com.howtosay.business.modules.decision.enums.FailureEnum;
import com.howtosay.business.modules.decision.error.DecisionException;
import com.howtosay.business.modules.room.domain.entity.Room;
import com.howtosay.business.modules.room.domain.entity.RoomEvent;
import com.howtosay.business.modules.room.domain.repository.RoomEventRepository;
import com.howtosay.business.modules.room.domain.repository.RoomRepository;
import com.howtosay.business.modules.room.enums.EventKindEnum;
import com.howtosay.business.modules.round.domain.repository.AnswerRepository;
import com.howtosay.business.modules.round.domain.repository.RoundWorkRepository;
import com.howtosay.business.modules.round.domain.value.Questionnaire;
import com.howtosay.business.modules.round.domain.value.RoundSnapshot;
import com.howtosay.business.modules.round.enums.PhaseEnum;
import com.howtosay.business.modules.round.infrastructure.converter.RoundConverter;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class DecisionJobServiceImpl implements DecisionJobService {
    private final DecisionJobRepository jobs;
    private final RoomRepository rooms;
    private final RoundWorkRepository rounds;
    private final AnswerRepository answers;
    private final RoomEventRepository events;
    private final RoundConverter converter;
    private final DatabaseClock clock;
    private final TransactionTemplate transactions;

    public DecisionJobServiceImpl(DecisionJobRepository jobs, RoomRepository rooms,
                                  RoundWorkRepository rounds, AnswerRepository answers,
                                  RoomEventRepository events, RoundConverter converter,
                                  DatabaseClock clock, PlatformTransactionManager transactionManager) {
        this.jobs = jobs;
        this.rooms = rooms;
        this.rounds = rounds;
        this.answers = answers;
        this.events = events;
        this.converter = converter;
        this.clock = clock;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    @Override
    public Optional<DecisionInput> claimNext() {
        return transactions.execute(status -> claimNextTx());
    }

    private Optional<DecisionInput> claimNextTx() {
        Optional<DecisionJobRecord> candidateOpt = jobs.findClaimCandidate();
        if (candidateOpt.isEmpty()) return Optional.empty();
        DecisionJobRecord candidate = candidateOpt.get();
        Optional<Room> roomOpt = rooms.lockById(candidate.roomId());
        if (roomOpt.isEmpty() || roomOpt.get().dissolvedAt() != null
                || !candidate.roundId().equals(roomOpt.get().currentRoundId())) {
            jobs.cancelPending(candidate.jobId());
            return Optional.empty();
        }
        Room room = roomOpt.get();
        Optional<RoundSnapshot> roundOpt = rounds.lockById(room.roomId(), candidate.roundId());
        if (roundOpt.isEmpty()) {
            jobs.cancelPending(candidate.jobId());
            return Optional.empty();
        }
        RoundSnapshot round = roundOpt.get();
        if (round.phase() != PhaseEnum.DECIDING || !candidate.jobId().equals(round.activeJobId())
                || round.collectionClosedAt() == null) {
            jobs.cancelPending(candidate.jobId());
            return Optional.empty();
        }
        Optional<DecisionJobRecord> lockedOpt = jobs.lockById(candidate.jobId());
        if (lockedOpt.isEmpty() || !"PENDING".equals(lockedOpt.get().status())) {
            return Optional.empty();
        }
        DecisionJobRecord locked = lockedOpt.get();
        Instant now = clock.now();
        if (!jobs.markRunning(candidate.jobId(), now.plus(LEASE))) return Optional.empty();
        try {
            String session = room.agentSessionId();
            if (session == null) {
                session = IdUtils.newId();
                rooms.setSession(room.roomId(), session);
            }
            List<List<Questionnaire.Entry>> entries = round.questionnaire() == null
                    ? List.of() : answers.findEntriesByRound(candidate.roundId());
            DecisionInput input = new DecisionInput(candidate.jobId(), round.goal(), round.prompt(),
                    round.questionnaire(), entries, round.collectionClosedAt(),
                    session, room.agentHeadJobId() == null ? "" : room.agentHeadJobId(), locked.attempt() == 2);
            return Optional.of(input);
        } catch (BusinessException | IllegalArgumentException | IllegalStateException invalid) {
            failLocked(room, round, locked, new DecisionException(FailureEnum.INVALID_RESULT, false), now);
            return Optional.empty();
        }
    }

    @Override
    public void complete(String jobId, Proposal proposal) {
        if (jobId == null || proposal == null) return;
        transactions.executeWithoutResult(status -> completeTx(jobId, proposal));
    }

    private void completeTx(String jobId, Proposal proposal) {
        Optional<DecisionJobRecord> metaOpt = jobs.findById(jobId);
        if (metaOpt.isEmpty()) return;
        DecisionJobRecord meta = metaOpt.get();
        Optional<Room> roomOpt = rooms.lockById(meta.roomId());
        if (roomOpt.isEmpty()) return;
        Room room = roomOpt.get();
        if (room.dissolvedAt() != null || !meta.roundId().equals(room.currentRoundId())) return;
        Optional<RoundSnapshot> roundOpt = rounds.lockById(room.roomId(), meta.roundId());
        if (roundOpt.isEmpty()) return;
        RoundSnapshot round = roundOpt.get();
        if (round.phase() != PhaseEnum.DECIDING || !jobId.equals(round.activeJobId())) return;
        Optional<DecisionJobRecord> jobOpt = jobs.lockById(jobId);
        if (jobOpt.isEmpty()) return;
        DecisionJobRecord job = jobOpt.get();
        Instant now = clock.now();
        if (!"RUNNING".equals(job.status()) || !leaseValid(job, now)) return;
        if (!jobs.markSucceeded(jobId)) return;
        String proposalJson = converter.writeProposal(proposal);
        rounds.markPublished(meta.roundId(), proposalJson);
        appendEvent(room.roomId(), meta.roundId(), EventKindEnum.PUBLISHED, "提案已生成，请查看",
                now, proposalJson, null);
        answers.deleteByRound(meta.roundId());
        if (proposal.mode() == ModeEnum.DEMO) {
            rooms.bumpRevision(room.roomId());
        } else {
            rooms.publishHead(room.roomId(), jobId);
        }
    }

    @Override
    public void fail(String jobId, DecisionException failure) {
        if (jobId == null) return;
        DecisionException controlled = failure == null
                ? new DecisionException(FailureEnum.UPSTREAM, false) : failure;
        transactions.executeWithoutResult(status -> failTx(jobId, controlled));
    }

    private void failTx(String jobId, DecisionException failure) {
        Optional<DecisionJobRecord> metaOpt = jobs.findById(jobId);
        if (metaOpt.isEmpty()) return;
        DecisionJobRecord meta = metaOpt.get();
        Optional<Room> roomOpt = rooms.lockById(meta.roomId());
        if (roomOpt.isEmpty()) return;
        Room room = roomOpt.get();
        if (room.dissolvedAt() != null || !meta.roundId().equals(room.currentRoundId())) return;
        Optional<RoundSnapshot> roundOpt = rounds.lockById(room.roomId(), meta.roundId());
        if (roundOpt.isEmpty()) return;
        RoundSnapshot round = roundOpt.get();
        if (round.phase() != PhaseEnum.DECIDING || !jobId.equals(round.activeJobId())) return;
        Optional<DecisionJobRecord> jobOpt = jobs.lockById(jobId);
        if (jobOpt.isEmpty()) return;
        DecisionJobRecord job = jobOpt.get();
        Instant now = clock.now();
        if (!"RUNNING".equals(job.status()) || !leaseValid(job, now)) return;
        failLocked(room, round, job, failure, now);
    }

    private void failLocked(Room room, RoundSnapshot round, DecisionJobRecord job,
                            DecisionException failure, Instant now) {
        boolean canRetry = failure.canRetry(job.attempt());
        String code = failure.failure().name();
        if (!jobs.markFailed(job.jobId(), code)) return;
        rounds.markFailed(round.roundId(), code, canRetry);
        appendEvent(room.roomId(), round.roundId(), EventKindEnum.FAILED, "生成失败，请稍后重试",
                now, null, null);
        if (!canRetry) answers.deleteByRound(round.roundId());
        rooms.bumpRevision(room.roomId());
    }

    @Override
    public void expireLeases() {
        Instant now = clock.now();
        for (DecisionJobRecord job : jobs.findExpiredRunning(now)) {
            transactions.executeWithoutResult(status -> expireOne(job.jobId()));
        }
    }

    private void expireOne(String jobId) {
        Optional<DecisionJobRecord> metaOpt = jobs.findById(jobId);
        if (metaOpt.isEmpty()) return;
        DecisionJobRecord meta = metaOpt.get();
        Optional<Room> roomOpt = rooms.lockById(meta.roomId());
        if (roomOpt.isEmpty()) {
            jobs.lockById(jobId).ifPresent(job -> jobs.markFailed(jobId, FailureEnum.TIMEOUT.name()));
            return;
        }
        Room room = roomOpt.get();
        Optional<RoundSnapshot> roundOpt = rounds.lockById(room.roomId(), meta.roundId());
        Optional<DecisionJobRecord> jobOpt = jobs.lockById(jobId);
        if (jobOpt.isEmpty()) return;
        DecisionJobRecord job = jobOpt.get();
        Instant now = clock.now();
        if (!"RUNNING".equals(job.status()) || job.leaseUntil() == null || now.isBefore(job.leaseUntil())) return;
        boolean active = room.dissolvedAt() == null
                && meta.roundId().equals(room.currentRoundId())
                && roundOpt.isPresent()
                && roundOpt.get().phase() == PhaseEnum.DECIDING
                && jobId.equals(roundOpt.get().activeJobId());
        if (active) {
            failLocked(room, roundOpt.get(), job, new DecisionException(FailureEnum.TIMEOUT, true), now);
        } else {
            jobs.markFailed(jobId, FailureEnum.TIMEOUT.name());
        }
    }

    private static boolean leaseValid(DecisionJobRecord job, Instant now) {
        return job.leaseUntil() != null && now.isBefore(job.leaseUntil());
    }

    private void appendEvent(String roomId, String roundId, EventKindEnum kind, String text,
                             Instant now, String proposalJson, String tallyJson) {
        long seq = events.nextSequence(roomId);
        events.insert(roomId, new RoomEvent(seq, roundId, kind, now, text, proposalJson, tallyJson));
    }
}
