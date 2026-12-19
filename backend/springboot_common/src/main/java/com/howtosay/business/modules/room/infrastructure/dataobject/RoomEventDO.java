package com.howtosay.business.modules.room.infrastructure.dataobject;

import java.time.LocalDateTime;

public class RoomEventDO {
    public Long seq;
    public String roundId;
    public String kind;
    public LocalDateTime createdAt;
    public String text;
    public String proposalJson;
    public String tallyJson;
}
