package com.howtosay.business.modules.round.infrastructure.converter;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.howtosay.business.common.error.BusinessException;
import com.howtosay.business.modules.decision.domain.value.Proposal;
import com.howtosay.business.modules.decision.enums.FailureEnum;
import com.howtosay.business.modules.round.domain.value.Questionnaire;
import com.howtosay.business.modules.round.domain.value.RoundMemberRecord;
import com.howtosay.business.modules.round.domain.value.RoundSnapshot;
import com.howtosay.business.modules.round.domain.value.Tally;
import com.howtosay.business.modules.round.enums.PhaseEnum;
import com.howtosay.business.modules.round.infrastructure.dataobject.RoundDO;
import com.howtosay.business.modules.round.infrastructure.dataobject.RoundMemberDO;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class RoundConverter {
    private final ObjectMapper json;

    public RoundConverter(ObjectMapper json) {
        this.json = json;
    }

    private record ConfigJson(String type, String prompt, String notice, List<SectionJson> sections,
                              @JsonProperty("collect_seconds") Integer collectSeconds) {}
    private record SectionJson(String key, String title) {}

    public RoundSnapshot toSnapshot(RoundDO row) {
        if (row == null) return null;
        try {
            ConfigJson config = json.readValue(row.configJson, ConfigJson.class);
            Questionnaire questionnaire = "DIRECT".equals(config.type()) ? null :
                    new Questionnaire(config.sections().stream()
                            .map(section -> new Questionnaire.Section(section.key(), section.title())).toList());
            Proposal proposal = row.proposalJson == null || row.proposalJson.isBlank()
                    ? null : json.readValue(row.proposalJson, Proposal.class);
            Tally tally = row.tallyJson == null || row.tallyJson.isBlank()
                    ? null : json.readValue(row.tallyJson, Tally.class);
            FailureEnum failure = row.failure == null || row.failure.isBlank()
                    ? null : FailureEnum.valueOf(row.failure);
            return new RoundSnapshot(row.id, row.number == null ? 0 : row.number,
                    PhaseEnum.valueOf(row.phase), row.goal,
                    config.prompt() == null ? "" : config.prompt(),
                    config.notice() == null ? "" : config.notice(),
                    questionnaire,
                    config.collectSeconds() == null ? 0 : config.collectSeconds(),
                    row.promptRev == null ? 0 : row.promptRev,
                    row.noticeRev == null ? 0 : row.noticeRev,
                    row.eligibleCount == null ? 0 : row.eligibleCount,
                    fromDb(row.deadlineAt), fromDb(row.collectionClosedAt), row.activeJobId,
                    proposal, tally, failure, Boolean.TRUE.equals(row.canRetry));
        } catch (JsonProcessingException | BusinessException | IllegalArgumentException error) {
            throw new IllegalStateException("invalid round snapshot", error);
        }
    }

    public RoundMemberRecord toMember(RoundMemberDO row) {
        if (row == null) return null;
        return new RoundMemberRecord(row.membershipEpoch == null ? 0 : row.membershipEpoch,
                Boolean.TRUE.equals(row.submitted), Boolean.TRUE.equals(row.voted));
    }

    public String writeProposal(Proposal proposal) {
        try {
            return json.writeValueAsString(proposal);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("invalid proposal", error);
        }
    }

    public String writeTally(Tally tally) {
        try {
            return json.writeValueAsString(tally);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("invalid tally", error);
        }
    }

    public String writeConfig(String prompt, String notice, Questionnaire questionnaire, int collectSeconds) {
        try {
            if (questionnaire == null) {
                return json.writeValueAsString(java.util.Map.of("type", "DIRECT", "prompt", prompt, "notice", notice));
            }
            var sections = questionnaire.sections().stream()
                    .map(section -> {
                        var item = new java.util.LinkedHashMap<String, Object>();
                        item.put("key", section.key());
                        item.put("title", section.title());
                        return item;
                    })
                    .toList();
            var config = new java.util.LinkedHashMap<String, Object>();
            config.put("type", "QUESTIONNAIRE");
            config.put("prompt", prompt == null ? "" : prompt);
            config.put("notice", notice == null ? "" : notice);
            config.put("sections", sections);
            config.put("collect_seconds", collectSeconds);
            return json.writeValueAsString(config);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("invalid round config", error);
        }
    }

    private static java.time.Instant fromDb(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }
}
