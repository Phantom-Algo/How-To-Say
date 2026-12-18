package com.howtosay.business.modules.round.enums;

public enum PhaseEnum {
    COLLECTING, DECIDING, PUBLISHED, VOTING, CLOSED, EMPTY, FAILED;

    public boolean allowsNextRound() {
        return this == PUBLISHED || this == CLOSED || this == EMPTY || this == FAILED;
    }
}
