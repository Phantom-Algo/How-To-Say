package com.howtosay.business.modules.account.domain.entity;

public record Account(String id, String username, String passwordHash) {
    @Override public String toString() { return "Account[redacted]"; }
}
