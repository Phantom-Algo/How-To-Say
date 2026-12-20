package com.howtosay.business.modules.decision.domain.value;

import com.howtosay.business.modules.decision.enums.BasisEnum;
import com.howtosay.business.modules.decision.enums.ModeEnum;
import java.time.Instant;
import java.util.List;
import java.util.Set;

public record Proposal(String title, String action, List<String> reasons, List<Evidence> evidence,
                       List<String> warnings, ModeEnum mode, List<Conflict> conflicts) {
    public record Evidence(String source, String fact, Instant observedAt) {
        public Evidence {
            if (!Set.of("group", "amap_mcp", "open_meteo", "campus_demo").contains(source)
                    || observedAt == null) throw invalid();
            check(fact);
        }
    }

    public record Conflict(String issue, String chosen, String reason, BasisEnum basis) {
        public Conflict {
            check(issue);
            check(chosen);
            check(reason);
            if (basis == null) throw invalid();
        }
    }

    public Proposal {
        check(title);
        check(action);
        reasons = List.copyOf(reasons);
        evidence = List.copyOf(evidence);
        warnings = List.copyOf(warnings);
        conflicts = List.copyOf(conflicts);
        if (reasons.isEmpty() || evidence.isEmpty()
                || mode == null || (mode == ModeEnum.DEGRADED && warnings.isEmpty())
                || (mode != ModeEnum.DEMO && evidence.stream().anyMatch(e -> e.source().equals("campus_demo")))) {
            throw invalid();
        }
        reasons.forEach(Proposal::check);
        warnings.forEach(Proposal::check);
    }

    private static void check(String text) {
        if (text == null || text.isBlank()) throw invalid();
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("invalid proposal");
    }
}
