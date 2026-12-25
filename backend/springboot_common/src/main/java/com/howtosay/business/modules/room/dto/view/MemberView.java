package com.howtosay.business.modules.room.dto.view;

import com.howtosay.business.modules.room.enums.RoleEnum;

public record MemberView(String userId, String username, RoleEnum role) {}
