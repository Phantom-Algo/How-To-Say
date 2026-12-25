package com.howtosay.business.modules.room.infrastructure.dataobject;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("rooms")
public class RoomDO {
    @TableId public String roomId;
    public String ownerId;
    public String goal;
    public String notice;
    public Integer noticeRev;
    public String code;
    public LocalDateTime codeExpiresAt;
    public String currentRoundId;
    public String agentSessionId;
    public String agentHeadJobId;
    public Integer revision;
    public Long lastEventSeq;
    public LocalDateTime dissolvedAt;
}
