package com.howtosay.business.modules.decision.infrastructure.client;

import com.google.protobuf.Timestamp;
import com.google.protobuf.util.Timestamps;
import com.howtosay.agent.v1.*;
import com.howtosay.business.modules.decision.domain.value.DecisionInput;
import com.howtosay.business.modules.decision.domain.value.Proposal;
import com.howtosay.business.modules.decision.enums.*;
import com.howtosay.business.modules.decision.error.DecisionException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.regex.Pattern;

public final class DecisionProtoAdapter {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Pattern CONTACT = Pattern.compile(
            "(?iu)(?:\\+?86[- ]?)?1[3-9][0-9]{9}|[\\w.+-]+@[\\w.-]+\\.[a-z]{2,}"
            + "|(?:账号|微信|QQ|学号)[:：\\s]*[\\w一-鿿-]+|@[\\w一-鿿-]+");

    private DecisionProtoAdapter() {}

    private static String scrub(String text) {
        return CONTACT.matcher(text).replaceAll("＊");
    }

    public static DecisionRequest encode(DecisionInput input) {
        var time = Timestamp.newBuilder().setSeconds(input.asOf().getEpochSecond()).setNanos(input.asOf().getNano());
        var request = DecisionRequest.newBuilder().setJobId(input.jobId()).setAsOf(time)
                .setSessionId(input.sessionId()).setParentJobId(input.parentJobId())
                .setGoal(scrub(input.goal())).setPrompt(scrub(input.prompt()));
        if (input.questionnaire() == null) {
            return request.setInputType(DecisionRequest.InputType.DIRECT).build();
        }
        // Keys are arbitrary client input. Generate aliases locally and disambiguate redacted titles.
        var aliases = new HashMap<String, String>();
        var titles = new HashSet<String>();
        for (var section : input.questionnaire().sections()) {
            String alias = "q" + (aliases.size() + 1);
            aliases.put(section.key(), alias);
            String title = scrub(section.title());
            if (!titles.add(title)) {
                int n = 1;
                do {
                    title = "问题 " + n++;
                } while (!titles.add(title));
            }
            request.addSections(Section.newBuilder().setKey(alias).setTitle(title));
        }
        var shuffled = new ArrayList<>(input.answers());
        Collections.shuffle(shuffled, RANDOM);
        for (var entries : shuffled) {
            var answer = Answer.newBuilder();
            entries.forEach(e -> answer.addEntries(Entry.newBuilder().setKey(aliases.get(e.key())).setText(scrub(e.text()))));
            request.addAnswers(answer);
        }
        return request.build();
    }

    public static Proposal decode(String jobId, DecisionResult result) {
        if (!jobId.equals(result.getJobId()) || !result.hasProposal()) throw invalid();
        var p = result.getProposal();
        try {
            var evidence = p.getEvidenceList().stream().map(e -> {
                if (!e.hasObservedAt() || !Timestamps.isValid(e.getObservedAt())) throw invalid();
                var ts = e.getObservedAt();
                return new Proposal.Evidence(e.getSource(), e.getFact(), Instant.ofEpochSecond(ts.getSeconds(), ts.getNanos()));
            }).toList();
            var conflicts = p.getConflictsList().stream().map(c -> new Proposal.Conflict(
                    c.getIssue(), c.getChosen(), c.getReason(), BasisEnum.valueOf(c.getBasis().name()))).toList();
            return new Proposal(p.getTitle(), p.getAction(), p.getReasonsList(), evidence,
                    p.getWarningsList(), ModeEnum.valueOf(p.getMode().name()), conflicts);
        } catch (IllegalArgumentException ex) {
            throw invalid();
        }
    }

    private static DecisionException invalid() {
        return new DecisionException(FailureEnum.INVALID_RESULT, true);
    }
}
