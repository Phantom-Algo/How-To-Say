package com.howtosay.business.modules.round.app.query;

import com.howtosay.business.modules.round.dto.query.PreviousAnswerQuery;
import com.howtosay.business.modules.round.dto.view.PreviousAnswerView;

public interface RoundQueryService {
    PreviousAnswerView previousAnswer(PreviousAnswerQuery query);
}
