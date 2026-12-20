package com.howtosay.business;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.protobuf.util.JsonFormat;
import com.howtosay.agent.v1.DecisionRequest;
import com.howtosay.agent.v1.DecisionResult;
import com.howtosay.business.modules.decision.domain.value.DecisionInput;
import com.howtosay.business.modules.decision.enums.FailureEnum;
import com.howtosay.business.modules.decision.enums.ModeEnum;
import com.howtosay.business.modules.decision.error.DecisionException;
import com.howtosay.business.modules.decision.infrastructure.client.*;
import com.howtosay.business.modules.round.domain.value.Questionnaire;
import io.grpc.Status;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import static org.assertj.core.api.Assertions.*;

class DecisionContractTest {
    private static String example(String name) throws Exception {
        try (var data = new ClassPathResource("grpc-examples.json").getInputStream()) {
            return new ObjectMapper().readTree(data).required(name).toString();
        }
    }

    static DecisionInput sample() throws Exception {
        var b = DecisionRequest.newBuilder();
        JsonFormat.parser().merge(example("DecisionRequest"), b);
        var question = new Questionnaire(b.getSectionsList().stream()
                .map(s -> new Questionnaire.Section(s.getKey(), s.getTitle())).toList());
        var answers = b.getAnswersList().stream().map(a -> a.getEntriesList().stream()
                .map(e -> new Questionnaire.Entry(e.getKey(), e.getText())).toList()).toList();
        return new DecisionInput(UUID.randomUUID().toString(), b.getGoal(), b.getPrompt(), question, answers,
                java.time.Instant.ofEpochSecond(b.getAsOf().getSeconds(), b.getAsOf().getNanos()));
    }

    @Test
    void directAndClearExamplesUseSessionWithoutQuestionnaire() throws Exception {
        var direct = DecisionRequest.newBuilder();
        JsonFormat.parser().merge(example("DirectRequest"), direct);
        assertThat(direct.getInputType()).isEqualTo(DecisionRequest.InputType.DIRECT);
        assertThat(direct.getAnswersCount() + direct.getSectionsCount()).isZero();
        var clear = com.howtosay.agent.v1.ClearHistoryRequest.newBuilder();
        JsonFormat.parser().merge(example("ClearHistoryRequest"), clear);
        assertThat(clear.getSessionId()).isNotEmpty().isEqualTo(direct.getSessionId());
    }

    @Test
    void stubIsDemoAndInputIsSanitized() throws Exception {
        var input = sample();
        var gateway = new StubDecisionGateway(new ObjectMapper());
        assertThat(gateway.decide(input).mode()).isEqualTo(ModeEnum.DEMO);
        var privateInput = new DecisionInput(input.jobId(), input.goal(), "账号:abc 13800000000 sample@example.org",
                input.questionnaire(), input.answers(), input.asOf());
        assertThat(DecisionProtoAdapter.encode(privateInput).getPrompt()).isEqualTo("＊ ＊ ＊");
    }

    @Test
    void rejectMismatchedOrMalformedResults() throws Exception {
        var b = DecisionResult.newBuilder();
        JsonFormat.parser().merge(example("DecisionResult"), b);
        String job = b.getJobId();
        assertThatThrownBy(() -> DecisionProtoAdapter.decode("old", b.build())).isInstanceOf(DecisionException.class);
        for (int value : new int[]{0, 1, 99}) {
            b.getProposalBuilder().setModeValue(value);
            assertThatThrownBy(() -> DecisionProtoAdapter.decode(job, b.build())).isInstanceOf(DecisionException.class);
        }
        b.getProposalBuilder().setModeValue(3).getEvidenceBuilder(0).clearObservedAt();
        assertThatThrownBy(() -> DecisionProtoAdapter.decode(job, b.build())).isInstanceOf(DecisionException.class);
    }

    @Test
    void longProposalSurvivesDecodingWithoutTruncation() throws Exception {
        var result = DecisionResult.newBuilder();
        JsonFormat.parser().merge(example("DecisionResult"), result);
        String text = "路线和网页依据".repeat(100);
        var proposal = result.getProposalBuilder().setTitle(text).setAction(text)
                .clearReasons().clearWarnings();
        var evidence = proposal.getEvidence(0).toBuilder().setFact(text).build();
        proposal.clearEvidence();
        for (int i = 0; i < 8; i++) {
            proposal.addReasons(text).addWarnings(text).addEvidence(evidence);
        }
        proposal.addConflictsBuilder().setIssue(text).setChosen(text).setReason(text)
                .setBasis(com.howtosay.agent.v1.Conflict.Basis.FEASIBILITY);
        var decoded = DecisionProtoAdapter.decode(result.getJobId(), result.build());
        assertThat(decoded.title()).isEqualTo(text);
        assertThat(decoded.action()).isEqualTo(text);
        assertThat(decoded.reasons()).hasSize(8).containsOnly(text);
        assertThat(decoded.warnings()).hasSize(8).containsOnly(text);
        assertThat(decoded.evidence()).hasSize(8).allMatch(item -> item.fact().equals(text));
        assertThat(decoded.conflicts().getLast().reason()).isEqualTo(text);
        proposal.setAction("   ");
        assertThatThrownBy(() -> DecisionProtoAdapter.decode(result.getJobId(), result.build()))
                .isInstanceOf(DecisionException.class);
    }

    @Test
    void errorMappingAndRetryBudget() {
        assertThat(GrpcDecisionGateway.mapError(Status.Code.DATA_LOSS).failure()).isEqualTo(FailureEnum.INVALID_RESULT);
        assertThat(GrpcDecisionGateway.mapError(Status.Code.DEADLINE_EXCEEDED).failure()).isEqualTo(FailureEnum.TIMEOUT);
        assertThat(GrpcDecisionGateway.mapError(Status.Code.UNAUTHENTICATED).canRetry(1)).isFalse();
        var temporary = GrpcDecisionGateway.mapError(Status.Code.UNAVAILABLE);
        assertThat(temporary.canRetry(1)).isTrue();
        assertThat(temporary.canRetry(2)).isFalse();
    }

    @Test
    void aliasesAndRedactedTitleCollisions() {
        var questions = new Questionnaire(java.util.List.of(
                new Questionnaire.Section("13800000000", "@alice"),
                new Questionnaire.Section("private@example.org", "@bob")));
        var entries = questions.sections().stream().map(s -> new Questionnaire.Entry(s.key(), "")).toList();
        var request = DecisionProtoAdapter.encode(new DecisionInput("id", "goal", "", questions,
                java.util.List.of(entries), java.time.Instant.EPOCH));
        assertThat(request.getSectionsList()).extracting(s -> s.getTitle()).doesNotHaveDuplicates();
        assertThat(request.getSectionsList()).extracting(s -> s.getKey()).containsExactly("q1", "q2");
        assertThat(request.getAnswers(0).getEntriesList()).extracting(e -> e.getKey()).containsExactly("q1", "q2");
    }

    @Test
    void fullLoad() throws Exception {
        var sections = java.util.stream.IntStream.range(0, 10)
                .mapToObj(i -> new Questionnaire.Section("key" + i, "问题" + i)).toList();
        var entries = sections.stream().map(s -> new Questionnaire.Entry(s.key(), "🌙".repeat(300))).toList();
        var input = new DecisionInput("j", "goal", "", new Questionnaire(sections),
                java.util.Collections.nCopies(200, entries), sample().asOf());
        assertThat(DecisionProtoAdapter.encode(input).getSerializedSize()).isBetween(2400000, 4194304);
    }
}
