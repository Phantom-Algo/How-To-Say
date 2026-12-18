package com.howtosay.business.modules.round.domain.value;

public record Tally(int yes, int no, int missed, boolean passed) {
    public Tally {
        if (yes < 0 || no < 0 || missed < 0 || yes + no + (long) missed > 200 || passed != (yes > no)) {
            throw new IllegalArgumentException("invalid tally");
        }
    }

    public static Tally settle(int eligible, int yes, int no) {
        return new Tally(yes, no, eligible - yes - no, yes > no);
    }
}
