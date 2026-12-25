package com.howtosay.business.modules.room.app.query.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.howtosay.business.common.error.BusinessException;
import com.howtosay.business.common.error.ErrorCodeEnum;
import com.howtosay.business.infrastructure.db.DatabaseClock;
import com.howtosay.business.modules.decision.domain.value.Proposal;
import com.howtosay.business.modules.decision.enums.FailureEnum;
import com.howtosay.business.modules.room.app.query.RoomQueryService;
import com.howtosay.business.modules.room.domain.entity.JoinRequest;
import com.howtosay.business.modules.room.domain.entity.Room;
import com.howtosay.business.modules.room.domain.entity.RoomEvent;
import com.howtosay.business.modules.room.domain.entity.RoomMember;
import com.howtosay.business.modules.room.domain.repository.JoinRequestRepository;
import com.howtosay.business.modules.room.domain.repository.RoomEventRepository;
import com.howtosay.business.modules.room.domain.repository.RoomMemberRepository;
import com.howtosay.business.modules.room.domain.repository.RoomRepository;
import com.howtosay.business.modules.room.domain.value.RoomPolicy;
import com.howtosay.business.modules.room.dto.query.RoomQuery;
import com.howtosay.business.modules.room.dto.view.ApplicantView;
import com.howtosay.business.modules.room.dto.view.DirectoryView;
import com.howtosay.business.modules.room.dto.view.FeedView;
import com.howtosay.business.modules.room.dto.view.MemberView;
import com.howtosay.business.modules.room.dto.view.RoomView;
import com.howtosay.business.modules.room.enums.RoleEnum;
import com.howtosay.business.modules.room.infrastructure.cache.RoomCache;
import com.howtosay.business.modules.round.domain.repository.RoundReadPort;
import com.howtosay.business.modules.round.domain.value.RoundMemberRecord;
import com.howtosay.business.modules.round.domain.value.RoundSnapshot;
import com.howtosay.business.modules.round.domain.value.Tally;
import com.howtosay.business.modules.round.enums.PhaseEnum;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RoomQueryServiceImpl implements RoomQueryService {
    private final RoomRepository rooms;
    private final RoomMemberRepository members;
    private final JoinRequestRepository requests;
    private final RoomEventRepository events;
    private final RoomCache roomCache;
    private final RoundReadPort roundReads;
    private final DatabaseClock clock;
    private final ObjectMapper json;

    public RoomQueryServiceImpl(RoomRepository rooms, RoomMemberRepository members,
                                JoinRequestRepository requests, RoomEventRepository events,
                                RoomCache roomCache, RoundReadPort roundReads,
                                DatabaseClock clock, ObjectMapper json) {
        this.rooms = rooms;
        this.members = members;
        this.requests = requests;
        this.events = events;
        this.roomCache = roomCache;
        this.roundReads = roundReads;
        this.clock = clock;
        this.json = json;
    }

    @Override
    @Transactional(readOnly = true)
    public RoomView getRoom(RoomQuery query) {
        Room room = requireRoom(query.roomId());
        RoomMember member = requireMember(query);

        RoomView.Shared shared = roomCache.readAuthorized(room.roomId(), room.revision(),
                () -> loadShared(room));
        Instant now = clock.now();
        RoleEnum role = query.userId().equals(room.ownerId()) ? RoleEnum.OWNER : RoleEnum.MEMBER;
        String visibleCode = room.code() != null && RoomPolicy.isCodeActive(now, room.codeExpiresAt())
                ? room.code() : null;
        RoundMemberRecord state = currentRoundState(room, member, query.userId());
        return new RoomView(shared, role, visibleCode, room.notice(), now,
                state != null, state != null && state.submitted(), state != null && state.voted());
    }

    private Room requireRoom(String roomId) {
        Room room = rooms.findById(roomId)
                .orElseThrow(() -> new BusinessException(ErrorCodeEnum.NOT_FOUND));
        if (room.dissolvedAt() != null) {
            throw new BusinessException(ErrorCodeEnum.DISSOLVED);
        }
        return room;
    }

    private RoomMember requireMember(RoomQuery query) {
        return members.find(query.roomId(), query.userId())
                .filter(found -> found.leftAt() == null)
                .orElseThrow(() -> new BusinessException(ErrorCodeEnum.FORBIDDEN));
    }

    @Override
    @Transactional(readOnly = true)
    public List<MemberView> listMembers(RoomQuery query) {
        Room room = requireRoom(query.roomId());
        requireMember(query);
        boolean owner = query.userId().equals(room.ownerId());
        return members.listActive(room.roomId()).stream()
                .map(profile -> new MemberView(owner ? profile.userId() : null, profile.username(),
                        profile.userId().equals(room.ownerId()) ? RoleEnum.OWNER : RoleEnum.MEMBER))
                .toList();
    }

    private RoomView.Shared loadShared(Room room) {
        int memberCount = members.countActive(room.roomId());
        RoomView.Round current = null;
        if (room.currentRoundId() != null) {
            RoundSnapshot snapshot = roundReads.findById(room.currentRoundId()).orElse(null);
            if (snapshot != null) current = toRoundView(room.roomId(), snapshot);
        }
        return new RoomView.Shared(room.roomId(), room.goal(), memberCount, room.revision(),
                room.lastEventSeq(), room.codeExpiresAt(), current);
    }

    private RoundMemberRecord currentRoundState(Room room, RoomMember member, String userId) {
        if (room.currentRoundId() == null) return null;
        return roundReads.findMember(room.currentRoundId(), userId)
                .filter(row -> row.membershipEpoch() == member.membershipEpoch())
                .orElse(null);
    }

    private RoomView.Round toRoundView(String roomId, RoundSnapshot snapshot) {
        PhaseEnum phase = snapshot.phase();
        Instant deadline = phase == PhaseEnum.COLLECTING || phase == PhaseEnum.VOTING
                ? snapshot.deadlineAt() : null;
        Proposal proposal = phase == PhaseEnum.PUBLISHED || phase == PhaseEnum.VOTING || phase == PhaseEnum.CLOSED
                ? snapshot.proposal() : null;
        Tally tally = phase == PhaseEnum.CLOSED ? snapshot.tally() : null;
        FailureEnum failure = phase == PhaseEnum.FAILED ? snapshot.failure() : null;
        boolean canRetry = phase == PhaseEnum.FAILED && snapshot.canRetry();
        RoundSnapshot template = snapshot.questionnaire() == null
                ? roundReads.findPreviousQuestionnaire(roomId, snapshot.number()).orElse(null) : null;
        return new RoomView.Round(snapshot.roundId(), snapshot.number(), phase, snapshot.goal(),
                snapshot.prompt(), snapshot.notice(), snapshot.questionnaire(),
                template == null ? snapshot.collectSeconds() : template.collectSeconds(),
                snapshot.promptRev(), snapshot.noticeRev(), snapshot.eligibleCount(), deadline,
                proposal, tally, failure, canRetry, template == null ? null : template.questionnaire());
    }

    @Override
    @Transactional(readOnly = true)
    public DirectoryView myRooms(String userId) {
        List<DirectoryView.Room> joined = rooms.findJoinedRooms(userId).stream()
                .map(room -> new DirectoryView.Room(room.roomId(), room.goal(),
                        userId.equals(room.ownerId()) ? RoleEnum.OWNER : RoleEnum.MEMBER, room.phase(),
                        room.createdAt(), room.lastMessageAt()))
                .toList();
        Map<String, JoinRequest> latestByRoom = new LinkedHashMap<>();
        for (JoinRequest request : requests.findByUser(userId)) {
            latestByRoom.putIfAbsent(request.roomId(), request);
        }
        List<DirectoryView.Application> applications = latestByRoom.values().stream()
                .map(request -> new DirectoryView.Application(request.roomId(),
                        request.requestId(), request.status()))
                .toList();
        return new DirectoryView(joined, applications);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ApplicantView> listRequests(RoomQuery query) {
        Room room = requireRoom(query.roomId());
        if (!query.userId().equals(room.ownerId())) {
            throw new BusinessException(ErrorCodeEnum.FORBIDDEN);
        }
        return requests.listPending(room.roomId()).stream()
                .map(applicant -> new ApplicantView(applicant.requestId(), applicant.username(),
                        applicant.createdAt()))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public FeedView listEvents(RoomQuery query, long after) {
        Room room = requireRoom(query.roomId());
        RoomMember member = requireMember(query);
        long effectiveAfter = Math.max(after, member.joinedAfterSeq());
        List<RoomEvent> rows = events.findAfter(room.roomId(), effectiveAfter, 51);
        boolean hasMore = rows.size() > 50;
        List<RoomEvent> page = hasMore ? rows.subList(0, 50) : rows;
        List<FeedView.Event> items = page.stream().map(event -> new FeedView.Event(
                event.seq(), event.roundId(), event.kind(), event.createdAt(), event.text(),
                parseProposal(event.proposalJson()), parseTally(event.tallyJson()))).toList();
        long nextAfter = items.isEmpty() ? after : items.get(items.size() - 1).seq();
        return new FeedView(items, nextAfter, hasMore);
    }

    private Proposal parseProposal(String value) {
        if (value == null) return null;
        try {
            return json.readValue(value, Proposal.class);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("invalid event proposal", error);
        }
    }

    private Tally parseTally(String value) {
        if (value == null) return null;
        try {
            return json.readValue(value, Tally.class);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("invalid event tally", error);
        }
    }
}
