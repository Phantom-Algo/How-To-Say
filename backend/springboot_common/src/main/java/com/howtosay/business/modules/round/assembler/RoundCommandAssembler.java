package com.howtosay.business.modules.round.assembler;

import com.howtosay.business.modules.round.domain.value.Questionnaire;
import com.howtosay.business.modules.round.dto.cmd.StartRoundCommand;
import com.howtosay.business.modules.round.dto.req.AnswerRequest;
import com.howtosay.business.modules.round.dto.req.StartRoundRequest;
import com.howtosay.business.modules.round.dto.req.StartDirectRequest;
import java.util.List;

import static com.howtosay.business.common.utils.TextUtils.*;

public final class RoundCommandAssembler {
    private RoundCommandAssembler() {}

    public static StartRoundCommand start(String userId, String roomId, StartRoundRequest input) {
        var config = input.config();
        if (input.previousRoundId() != null) requireLength("previous_round_id", input.previousRoundId(), 1, 64);
        var sections = config.sections().stream().map(s -> new Questionnaire.Section(s.key(), s.title())).toList();
        return new StartRoundCommand(userId, roomId, input.previousRoundId(),
                requireLength("expected_goal", trim(input.expectedGoal()), 1, 500),
                normalizeLines(requireLength("config.prompt", config.prompt(), 0, 1000)),
                normalizeLines(requireLength("config.notice", config.notice(), 0, 500)),
                new Questionnaire(sections), config.collectSeconds());
    }

    public static StartRoundCommand direct(String userId, String roomId, StartDirectRequest input) {
        if (input.previousRoundId() != null) requireLength("previous_round_id", input.previousRoundId(), 1, 64);
        return new StartRoundCommand(userId, roomId, input.previousRoundId(),
                requireLength("expected_goal", trim(input.expectedGoal()), 1, 500),
                requireLength("prompt", normalizeLines(input.prompt()), 1, 1000), null, null, 0);
    }

    public static List<Questionnaire.Entry> entries(AnswerRequest input) {
        return input.entries().stream().map(e ->
                new Questionnaire.Entry(e.key(), e.text())).toList();
    }
}
