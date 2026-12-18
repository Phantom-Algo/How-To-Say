package com.howtosay.business.modules.round.dto.cmd;

import com.howtosay.business.modules.round.domain.value.Questionnaire;

public record StartRoundCommand(String userId, String roomId, String previousRoundId, String expectedGoal,
                                String prompt, String notice, Questionnaire questionnaire, int collectSeconds) {}
