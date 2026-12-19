package com.howtosay.business.modules.decision.infrastructure.dataobject;

import java.time.LocalDateTime;

public class DecisionJobDO {
    public String jobId;
    public String roundId;
    public Integer attempt;
    public String status;
    public LocalDateTime leaseUntil;
    public String errorCode;
    public String roomId;
}
