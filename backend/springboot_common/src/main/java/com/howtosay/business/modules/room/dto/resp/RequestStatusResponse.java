package com.howtosay.business.modules.room.dto.resp;

import com.howtosay.business.modules.room.enums.RequestStatusEnum;

public record RequestStatusResponse(String roomId, String requestId, RequestStatusEnum status) {}
