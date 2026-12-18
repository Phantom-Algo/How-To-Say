package com.howtosay.business.modules.account.infrastructure.dataobject;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

@TableName("users")
public class UserDO {
    @TableId public String id;
    public String username;
    public String passwordHash;
}
