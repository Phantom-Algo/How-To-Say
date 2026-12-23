package com.howtosay.business.modules.decision.domain.value;

import com.howtosay.business.common.utils.TextUtils;
import com.howtosay.business.modules.round.domain.value.Questionnaire;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** Direct owner input or accepted anonymous submissions. No notice, room, account, membership or ballot fields. */
public record DecisionInput(String jobId, String goal, String prompt, Questionnaire questionnaire,
                            List<List<Questionnaire.Entry>> answers, Instant asOf,
                            String sessionId, String parentJobId, boolean manualRetry) {
    public DecisionInput(String jobId, String goal, String prompt, Questionnaire questionnaire,
                         List<List<Questionnaire.Entry>> answers, Instant asOf,
                         String sessionId, String parentJobId) {
        this(jobId, goal, prompt, questionnaire, answers, asOf, sessionId, parentJobId, false);
    }

    public DecisionInput(String jobId, String goal, String prompt, Questionnaire questionnaire,
                         List<List<Questionnaire.Entry>> answers, Instant asOf) {
        this(jobId, goal, prompt, questionnaire, answers, asOf, "", "");
    }

    public DecisionInput {
        TextUtils.requireLength("job_id", jobId, 1, 64);
        TextUtils.requireLength("goal", TextUtils.trim(goal), 1, 500);
        TextUtils.requireLength("prompt", prompt, 0, 1000);
        Objects.requireNonNull(asOf);
        answers = answers.stream().map(List::copyOf).toList();
        if (questionnaire == null) {
            if (sessionId.isBlank() || prompt.isBlank() || !answers.isEmpty()) {
                throw new IllegalArgumentException("invalid direct input");
            }
        } else {
            if (answers.isEmpty() || answers.size() > 200) throw new IllegalArgumentException("invalid answer count");
            answers.forEach(questionnaire::validateAnswer);
        }
    }

    @Override public String toString() { return "DecisionInput[redacted]"; }
}
