package com.howtosay.business.modules.round.dto.view;

import com.howtosay.business.modules.round.domain.value.Questionnaire;
import java.util.List;

public record PreviousAnswerView(String sourceRoundId, List<Questionnaire.Entry> entries) {}
