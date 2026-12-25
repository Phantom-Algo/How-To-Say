package com.howtosay.business.modules.room.domain.entity;

import java.time.Instant;

public record Room(String roomId, String ownerId, String goal, String code, Instant codeExpiresAt,
                   String currentRoundId, int revision, long lastEventSeq, Instant dissolvedAt,
                   String agentSessionId, String agentHeadJobId, String notice, int noticeRev) {
    public String noticeEventText(String next) {
        if (notice.equals(next)) return null;
        if (next.isEmpty()) return "群主已清空公告";
        return (notice.isEmpty() ? "群主设置了公告：" : "群主更新了公告：") + next;
    }
}
