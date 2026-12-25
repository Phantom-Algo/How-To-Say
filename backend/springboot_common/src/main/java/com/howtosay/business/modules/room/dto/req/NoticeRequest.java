package com.howtosay.business.modules.room.dto.req;

import com.howtosay.business.common.utils.TextUtils;

public record NoticeRequest(String notice) {
    public NoticeRequest {
        notice = TextUtils.normalizeLines(TextUtils.requireLength("notice", notice, 0, 500));
    }
}
