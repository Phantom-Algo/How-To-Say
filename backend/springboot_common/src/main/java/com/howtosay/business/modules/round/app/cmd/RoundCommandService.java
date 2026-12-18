package com.howtosay.business.modules.round.app.cmd;

import com.howtosay.business.modules.round.domain.value.Questionnaire;
import com.howtosay.business.modules.round.dto.cmd.RoundCommand;
import com.howtosay.business.modules.round.dto.cmd.StartRoundCommand;
import com.howtosay.business.modules.round.enums.ChoiceEnum;
import java.util.List;

public interface RoundCommandService {
    void startRound(StartRoundCommand command);
    void submitAnswer(RoundCommand command, List<Questionnaire.Entry> entries);
    void endCollection(RoundCommand command);
    void retryDecision(RoundCommand command);
    void startVote(RoundCommand command, int voteSeconds);
    void castVote(RoundCommand command, ChoiceEnum choice);
    void endVote(RoundCommand command);
    void closeIfDue(String roomId, String roundId);
}
