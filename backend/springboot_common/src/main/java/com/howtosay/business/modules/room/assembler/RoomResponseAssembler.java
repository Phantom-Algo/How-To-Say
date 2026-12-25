package com.howtosay.business.modules.room.assembler;

import com.howtosay.business.modules.decision.assembler.ProposalResponseAssembler;
import com.howtosay.business.modules.room.dto.resp.DepartureResponse;
import com.howtosay.business.modules.room.dto.resp.DirectoryResponse;
import com.howtosay.business.modules.room.dto.resp.FeedResponse;
import com.howtosay.business.modules.room.dto.resp.JoinOutcomeResponse;
import com.howtosay.business.modules.room.dto.resp.MemberListResponse;
import com.howtosay.business.modules.room.dto.resp.PendingListResponse;
import com.howtosay.business.modules.room.dto.resp.RequestStatusResponse;
import com.howtosay.business.modules.room.dto.resp.RoomResponse;
import com.howtosay.business.modules.room.dto.result.ApplicationResult;
import com.howtosay.business.modules.room.dto.view.ApplicantView;
import com.howtosay.business.modules.room.dto.view.DirectoryView;
import com.howtosay.business.modules.room.dto.view.FeedView;
import com.howtosay.business.modules.room.dto.view.MemberView;
import com.howtosay.business.modules.room.dto.view.RoomView;
import com.howtosay.business.modules.room.enums.DepartureEnum;
import com.howtosay.business.modules.round.dto.resp.RoundResponse;
import com.howtosay.business.modules.round.dto.resp.TallyResponse;
import java.util.List;

public final class RoomResponseAssembler {
    private RoomResponseAssembler() {}

    public static RoomResponse toResponse(RoomView view) {
        var shared = view.shared();
        return new RoomResponse(shared.roomId(), shared.goal(), view.notice(), view.code(), view.role(), shared.memberCount(),
                view.serverNow(), shared.revision(), round(view), shared.codeExpiresAt(), shared.lastEventSeq());
    }

    public static DirectoryResponse toDirectoryResponse(DirectoryView view) {
        var rooms = view.rooms().stream()
                .map(room -> new DirectoryResponse.Summary(room.roomId(), room.goal(), room.role(), room.phase(),
                        room.createdAt(), room.lastMessageAt()))
                .toList();
        var applications = view.applications().stream()
                .map(app -> new RequestStatusResponse(app.roomId(), app.requestId(), app.status()))
                .toList();
        return new DirectoryResponse(rooms, applications);
    }

    public static MemberListResponse toMemberListResponse(List<MemberView> members) {
        return new MemberListResponse(members.stream()
                .map(member -> new MemberListResponse.Member(member.userId(), member.username(), member.role()))
                .toList());
    }

    public static PendingListResponse toPendingListResponse(List<ApplicantView> applicants) {
        return new PendingListResponse(applicants.stream()
                .map(a -> new PendingListResponse.Applicant(a.requestId(), a.username(), a.createdAt()))
                .toList());
    }

    public static JoinOutcomeResponse toJoinOutcomeJoined(RoomView view) {
        return new JoinOutcomeResponse("JOINED", toResponse(view), null);
    }

    public static JoinOutcomeResponse toJoinOutcomePending(ApplicationResult result) {
        return new JoinOutcomeResponse("PENDING", null, toRequestStatus(result));
    }

    public static RequestStatusResponse toRequestStatus(ApplicationResult result) {
        return new RequestStatusResponse(result.roomId(), result.requestId(), result.status());
    }

    public static DepartureResponse toDepartureResponse(DepartureEnum state) {
        return new DepartureResponse(state);
    }

    public static FeedResponse toFeedResponse(FeedView view) {
        var items = view.items().stream().map(event -> new FeedResponse.Event(
                event.seq(), event.roundId(), event.kind(), event.createdAt(), event.text(),
                event.proposal() == null ? null : ProposalResponseAssembler.toResponse(event.proposal()),
                event.tally() == null ? null : new TallyResponse(event.tally().yes(), event.tally().no(),
                        event.tally().missed(), event.tally().passed()))).toList();
        return new FeedResponse(items, view.nextAfter(), view.hasMore());
    }

    private static RoundResponse round(RoomView view) {
        var r = view.shared().current();
        if (r == null) return null;
        boolean direct = r.questionnaire() == null;
        var questionnaire = direct ? r.template() : r.questionnaire();
        var sections = questionnaire == null ? null : questionnaire.sections().stream()
                .map(s -> new RoundResponse.Section(s.key(), s.title())).toList();
        var config = direct ? new RoundResponse.Config("DIRECT", r.prompt(), r.notice(), null, null)
                : new RoundResponse.Config("QUESTIONNAIRE", r.prompt(), r.notice(), sections, r.collectSeconds());
        var template = direct && sections != null ? new RoundResponse.Template(sections, r.collectSeconds()) : null;
        var t = r.tally();
        return new RoundResponse(r.roundId(), r.number(), r.phase(), config, r.promptRev(), r.noticeRev(),
                r.eligibleCount(), r.deadlineAt(), view.submitted(), view.voted(),
                r.proposal() == null ? null : ProposalResponseAssembler.toResponse(r.proposal()),
                t == null ? null : new TallyResponse(t.yes(), t.no(), t.missed(), t.passed()),
                r.failure(), r.canRetry(), view.eligible(), r.goal(), template);
    }
}
