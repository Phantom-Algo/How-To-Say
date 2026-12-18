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
            check(fact, 120);
        }
    }

    public record Conflict(String issue, String chosen, String reason, BasisEnum basis) {
        public Conflict {
            check(issue, 120);
            check(chosen, 120);
            check(reason, 200);
            if (basis == null) throw invalid();
        }
    }

    public Proposal {
        check(title, 80);
        check(action, 250);
        reasons = List.copyOf(reasons);
        evidence = List.copyOf(evidence);
        warnings = List.copyOf(warnings);
        conflicts = List.copyOf(conflicts);
        if (reasons.isEmpty() || reasons.size() > 4 || evidence.isEmpty() || evidence.size() > 6
                || warnings.size() > 6 || mode == null || (mode == ModeEnum.DEGRADED && warnings.isEmpty())
                || (mode != ModeEnum.DEMO && evidence.stream().anyMatch(e -> e.source().equals("campus_demo")))) {
            throw invalid();
        }
        reasons.forEach(r -> check(r, 120));
        warnings.forEach(w -> check(w, 150));
    }

    private static void check(String text, int limit) {
        if (text == null || text.isBlank() || text.codePointCount(0, text.length()) > limit) throw invalid();
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("invalid proposal");
    }
}
