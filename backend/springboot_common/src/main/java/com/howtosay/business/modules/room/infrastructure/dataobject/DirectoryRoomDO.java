package com.howtosay.business.modules.room.infrastructure.dataobject;

import java.time.LocalDateTime;

public class DirectoryRoomDO {
    public String roomId;
    public String goal;
    public String ownerId;
    public String phase;
    public LocalDateTime createdAt;
    public LocalDateTime lastMessageAt;
}
