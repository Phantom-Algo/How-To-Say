package com.howtosay.business.modules.room.infrastructure.dataobject;

import java.time.LocalDateTime;

public class JoinRequestDO {
    public String requestId;
    public String roomId;
    public String userId;
    public LocalDateTime createdAt;
    public String status;
}
