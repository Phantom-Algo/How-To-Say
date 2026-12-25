package com.howtosay.business.modules.room.dto.resp;

import com.howtosay.business.modules.room.enums.RoleEnum;
import java.util.List;

public record MemberListResponse(List<Member> items) {
    public record Member(String userId, String username, RoleEnum role) {}
}
