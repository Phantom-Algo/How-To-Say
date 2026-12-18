package com.howtosay.business.modules.room.assembler;

import com.howtosay.business.modules.decision.assembler.ProposalResponseAssembler;
import com.howtosay.business.modules.room.dto.resp.RoomResponse;
import com.howtosay.business.modules.room.dto.view.RoomView;
import com.howtosay.business.modules.round.dto.resp.RoundResponse;
import com.howtosay.business.modules.round.dto.resp.TallyResponse;

public final class RoomResponseAssembler {
    private RoomResponseAssembler() {}

    public static RoomResponse toResponse(RoomView view) {
        var shared = view.shared();
        return new RoomResponse(shared.roomId(), shared.goal(), view.code(), view.role(), shared.memberCount(),
                view.serverNow(), shared.revision(), round(view), shared.codeExpiresAt(), shared.lastEventSeq());
    }

    private static RoundResponse round(RoomView view) {
        var r = view.shared().current();
        if (r == null) return null;
        var sections = r.questionnaire().sections().stream()
                .map(s -> new RoundResponse.Section(s.key(), s.title())).toList();
        var config = new RoundResponse.Config(r.prompt(), r.notice(), sections, r.collectSeconds());
        var t = r.tally();
        return new RoundResponse(r.roundId(), r.number(), r.phase(), config, r.promptRev(), r.noticeRev(),
                r.eligibleCount(), r.deadlineAt(), view.submitted(), view.voted(),
                r.proposal() == null ? null : ProposalResponseAssembler.toResponse(r.proposal()),
                t == null ? null : new TallyResponse(t.yes(), t.no(), t.missed(), t.passed()),
                r.failure(), r.canRetry(), view.eligible(), r.goal());
    }
}
