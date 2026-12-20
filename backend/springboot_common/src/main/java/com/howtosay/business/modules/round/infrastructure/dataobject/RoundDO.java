package com.howtosay.business.modules.round.infrastructure.dataobject;

import java.time.LocalDateTime;

public class RoundDO {
    public String id;
    public String roomId;
    public Integer number;
    public String phase;
    public String goal;
    public String configJson;
    public Integer promptRev;
    public Integer noticeRev;
    public Integer eligibleCount;
    public LocalDateTime deadlineAt;
    public LocalDateTime collectionClosedAt;
    public LocalDateTime closedAt;
    public String activeJobId;
    public String proposalJson;
    public String failure;
    public Boolean canRetry;
    public String tallyJson;
}
