package com.howtosay.business.modules.room.dto.result;

import com.howtosay.business.modules.room.enums.RequestStatusEnum;

public record ApplicationResult(String roomId, String requestId, RequestStatusEnum status) {}
