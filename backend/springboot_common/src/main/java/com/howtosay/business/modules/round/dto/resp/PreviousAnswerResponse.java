package com.howtosay.business.modules.round.dto.resp;

import java.util.List;

public record PreviousAnswerResponse(String sourceRoundId, List<Entry> entries) {
    public record Entry(String key, String text) {
        @Override public String toString() { return "Entry[redacted]"; }
    }
}
