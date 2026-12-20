package com.howtosay.business.modules.room.infrastructure.dataobject;

import java.time.LocalDateTime;

public class RoomMemberDO {
    public String roomId;
    public String userId;
    public Long membershipEpoch;
    public Long joinedAfterSeq;
    public LocalDateTime leftAt;
}
