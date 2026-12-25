package com.howtosay.business.modules.room.app.cmd.impl;

import com.howtosay.business.common.error.BusinessException;
import com.howtosay.business.common.error.ErrorCodeEnum;
import com.howtosay.business.common.utils.IdUtils;
import com.howtosay.business.infrastructure.db.DatabaseClock;
import com.howtosay.business.modules.room.app.cmd.RoomCommandService;
import com.howtosay.business.modules.room.domain.entity.JoinRequest;
import com.howtosay.business.modules.room.domain.entity.Room;
import com.howtosay.business.modules.room.domain.entity.RoomEvent;
import com.howtosay.business.modules.room.domain.entity.RoomMember;
import com.howtosay.business.modules.room.domain.repository.JoinRequestRepository;
import com.howtosay.business.modules.room.domain.repository.RoomCleanupPort;
import com.howtosay.business.modules.room.domain.repository.RoomEventRepository;
import com.howtosay.business.modules.room.domain.repository.RoomMemberRepository;
import com.howtosay.business.modules.room.domain.repository.RoomRepository;
import com.howtosay.business.modules.room.domain.value.RoomPolicy;
import com.howtosay.business.modules.room.dto.cmd.RoomCommand;
import com.howtosay.business.modules.room.dto.result.ApplicationResult;
import com.howtosay.business.modules.room.enums.DepartureEnum;
import com.howtosay.business.modules.room.enums.EventKindEnum;
import com.howtosay.business.modules.room.enums.RequestStatusEnum;
import com.howtosay.business.modules.room.enums.ReviewEnum;
import com.howtosay.business.modules.round.domain.repository.AnswerRepository;
import com.howtosay.business.modules.round.domain.repository.RoundWorkRepository;
import com.howtosay.business.modules.round.enums.PhaseEnum;
import java.time.Instant;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RoomCommandServiceImpl implements RoomCommandService {
    private static final int CODE_RETRY_LIMIT = 10;

    private final RoomRepository rooms;
    private final RoomEventRepository events;
    private final RoomMemberRepository members;
    private final JoinRequestRepository requests;
    private final RoomCleanupPort cleanup;
    private final DatabaseClock clock;
    private final RoundWorkRepository rounds;
    private final AnswerRepository answers;

    public RoomCommandServiceImpl(RoomRepository rooms, RoomMemberRepository members,
                                  RoomEventRepository events,
                                  JoinRequestRepository requests, RoomCleanupPort cleanup,
                                  DatabaseClock clock, RoundWorkRepository rounds, AnswerRepository answers) {
        this.rounds = rounds;
        this.answers = answers;
        this.rooms = rooms;
        this.events = events;
        this.members = members;
        this.requests = requests;
        this.cleanup = cleanup;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void clearAgentHistory(RoomCommand command) {
        Room room = requireLockedRoom(command.roomId());
        requireOwner(command.userId(), room);
        if (room.currentRoundId() != null) {
            var round = rounds.lockById(room.roomId(), room.currentRoundId())
                    .orElseThrow(() -> new BusinessException(ErrorCodeEnum.NOT_FOUND));
            if (!round.phase().allowsNextRound()) throw new BusinessException(ErrorCodeEnum.BAD_PHASE);
            if (round.phase() == PhaseEnum.FAILED && round.canRetry()) {
                rounds.markFailed(round.roundId(), round.failure().name(), false);
                answers.deleteByRound(round.roundId());
            }
        }
        rooms.retireSession(room);
        rooms.setSession(room.roomId(), IdUtils.newId());
        rooms.bumpRevision(room.roomId());
    }

    @Override
    @Transactional
    public String createRoom(String userId, String goal) {
        String normalizedGoal = RoomPolicy.goal(goal);
        Instant now = clock.now();
        String roomId = IdUtils.newId();
        rooms.clearExpiredCodes(now);
        insertWithUniqueCode(roomId, userId, normalizedGoal, now);
        members.insert(new RoomMember(roomId, userId, 1, 0, null));
        return roomId;
    }

    private void insertWithUniqueCode(String roomId, String userId, String goal, Instant now) {
        for (int attempt = 0; attempt < CODE_RETRY_LIMIT; attempt++) {
            String code = IdUtils.sixDigits();
            Room room = new Room(roomId, userId, goal, code, now.plus(RoomPolicy.CODE_TTL),
                    null, 0, 0, null, null, null, "", 0);
            try {
                rooms.insert(room);
                return;
            } catch (DuplicateKeyException duplicate) {
                if (attempt == CODE_RETRY_LIMIT - 1) {
                    throw new BusinessException(ErrorCodeEnum.INTERNAL);
                }
            }
        }
    }

    @Override
    @Transactional
    public void updateNotice(RoomCommand command, String notice) {
        Room room = requireLockedRoom(command.roomId());
        requireOwner(command.userId(), room);
        String text = room.noticeEventText(notice);
        if (text == null) return;
        rooms.updateNotice(room.roomId(), notice);
        rooms.bumpRevision(room.roomId());
        long seq = events.nextSequence(room.roomId());
        events.insert(room.roomId(), new RoomEvent(seq, null, EventKindEnum.NOTICE, clock.now(), text, null, null));
    }

    @Override
    @Transactional
    public void updateGoal(RoomCommand command, String goal) {
        Room room = requireLockedRoom(command.roomId());
        requireOwner(command.userId(), room);
        String normalizedGoal = RoomPolicy.goal(goal);
        rooms.updateGoal(room.roomId(), normalizedGoal);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public String joinRoom(String userId, String code) {
        String roomId = rooms.findByCode(code).map(Room::roomId)
                .orElseThrow(() -> new BusinessException(ErrorCodeEnum.CODE_EXPIRED));
        Room room = rooms.lockById(roomId)
                .orElseThrow(() -> new BusinessException(ErrorCodeEnum.CODE_EXPIRED));
        if (!code.equals(room.code()) || room.dissolvedAt() != null) {
            throw new BusinessException(ErrorCodeEnum.CODE_EXPIRED);
        }
        Instant now = clock.now();
        if (!RoomPolicy.isCodeActive(now, room.codeExpiresAt())) {
            throw new BusinessException(ErrorCodeEnum.CODE_EXPIRED);
        }
        grantMembership(room, userId);
        requests.closePending(room.roomId(), userId);
        return room.roomId();
    }

    @Override
    @Transactional
    public Optional<ApplicationResult> applyToRoom(RoomCommand command) {
        Room room = requireLockedRoom(command.roomId());
        Optional<RoomMember> member = members.find(room.roomId(), command.userId());
        if (member.isPresent() && member.get().leftAt() == null) {
            return Optional.empty();
        }
        Optional<JoinRequest> pending = requests.findPending(room.roomId(), command.userId());
        if (pending.isPresent()) {
            return Optional.of(result(pending.get()));
        }
        JoinRequest request = new JoinRequest(IdUtils.newId(), room.roomId(), command.userId(),
                clock.now(), RequestStatusEnum.PENDING);
        try {
            requests.insert(request);
        } catch (DuplicateKeyException duplicate) {
            JoinRequest existing = requests.findPending(room.roomId(), command.userId())
                    .orElseThrow(() -> new BusinessException(ErrorCodeEnum.INTERNAL));
            return Optional.of(result(existing));
        }
        return Optional.of(result(request));
    }

    @Override
    @Transactional
    public ApplicationResult reviewRequest(RoomCommand command, String requestId, ReviewEnum action) {
        Room room = requireLockedRoom(command.roomId());
        requireOwner(command.userId(), room);
        if (action == null) {
            throw new BusinessException(ErrorCodeEnum.INVALID_INPUT, "action", "请选择审核操作");
        }
        JoinRequest request = requests.findById(requestId)
                .filter(found -> room.roomId().equals(found.roomId()))
                .orElseThrow(() -> new BusinessException(ErrorCodeEnum.NOT_FOUND));
        if (request.status() != RequestStatusEnum.PENDING) {
            throw new BusinessException(ErrorCodeEnum.REQUEST_RESOLVED);
        }
        if (action == ReviewEnum.REJECT) {
            if (!requests.updatePendingStatus(requestId, RequestStatusEnum.REJECTED)) {
                throw new BusinessException(ErrorCodeEnum.REQUEST_RESOLVED);
            }
            return new ApplicationResult(room.roomId(), requestId, RequestStatusEnum.REJECTED);
        }
        grantMembership(room, request.userId());
        if (!requests.updatePendingStatus(requestId, RequestStatusEnum.APPROVED)) {
            throw new BusinessException(ErrorCodeEnum.REQUEST_RESOLVED);
        }
        return new ApplicationResult(room.roomId(), requestId, RequestStatusEnum.APPROVED);
    }

    @Override
    @Transactional
    public DepartureEnum leaveRoom(RoomCommand command) {
        Room room = requireLockedRoom(command.roomId());
        Instant now = clock.now();
        if (command.userId().equals(room.ownerId())) {
            rooms.retireSession(room);
            rooms.dissolve(room.roomId(), now);
            cleanup.dissolveRoomData(room.roomId());
            return DepartureEnum.DISSOLVED;
        }
        Optional<RoomMember> member = members.find(room.roomId(), command.userId());
        if (member.isEmpty() || member.get().leftAt() != null) {
            throw new BusinessException(ErrorCodeEnum.FORBIDDEN);
        }
        revokeMembership(room.roomId(), command.userId(), now);
        return DepartureEnum.LEFT;
    }

    @Override
    @Transactional
    public void removeMember(RoomCommand command, String userId) {
        Room room = requireLockedRoom(command.roomId());
        requireOwner(command.userId(), room);
        if (room.ownerId().equals(userId)) {
            throw new BusinessException(ErrorCodeEnum.INVALID_INPUT, "user_id", "不能移出群主");
        }
        if (members.find(room.roomId(), userId).filter(m -> m.leftAt() == null).isEmpty()) {
            throw new BusinessException(ErrorCodeEnum.INVALID_INPUT, "user_id", "该成员已不在群内");
        }
        revokeMembership(room.roomId(), userId, clock.now());
    }

    private void revokeMembership(String roomId, String userId, Instant now) {
        members.leave(roomId, userId, now);
        cleanup.deleteUserCopies(roomId, userId);
        rooms.bumpRevision(roomId);
    }

    /**
     * Shared by code join and owner approval. The room row must already be locked.
     * Returns true when membership was actually created or reactivated.
     */
    private boolean grantMembership(Room room, String userId) {
        Optional<RoomMember> existing = members.find(room.roomId(), userId);
        if (existing.isPresent() && existing.get().leftAt() == null) {
            return false;
        }
        if (members.countActive(room.roomId()) >= RoomPolicy.MAX_MEMBERS) {
            throw new BusinessException(ErrorCodeEnum.ROOM_FULL);
        }
        if (existing.isPresent()) {
            members.rejoin(room.roomId(), userId, room.lastEventSeq());
        } else {
            members.insert(new RoomMember(room.roomId(), userId, 1, room.lastEventSeq(), null));
        }
        rooms.bumpRevision(room.roomId());
        return true;
    }

    private Room requireLockedRoom(String roomId) {
        Room room = rooms.lockById(roomId)
                .orElseThrow(() -> new BusinessException(ErrorCodeEnum.NOT_FOUND));
        if (room.dissolvedAt() != null) {
            throw new BusinessException(ErrorCodeEnum.DISSOLVED);
        }
        return room;
    }

    private void requireOwner(String userId, Room room) {
        if (!userId.equals(room.ownerId())) {
            throw new BusinessException(ErrorCodeEnum.FORBIDDEN);
        }
    }

    private ApplicationResult result(JoinRequest request) {
        return new ApplicationResult(request.roomId(), request.requestId(), request.status());
    }
}
