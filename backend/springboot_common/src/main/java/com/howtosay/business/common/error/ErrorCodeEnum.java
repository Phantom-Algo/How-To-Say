package com.howtosay.business.common.error;

public enum ErrorCodeEnum {
    UNAUTHORIZED(401, "请重新登录"),
    FORBIDDEN(403, "无权执行此操作"),
    NOT_FOUND(404, "资源不存在"),
    USERNAME_TAKEN(409, "用户名已被使用"),
    ROOM_FULL(409, "群人数已满"),
    CODE_EXPIRED(409, "群码已过期，请通过群 ID 申请加入"),
    TOO_FEW_MEMBERS(409, "至少需要 3 人才能开始收集"),
    REQUEST_RESOLVED(409, "该申请已处理"),
    GOAL_CHANGED(409, "群目标已修改，请确认后再开始收集"),
    STALE_ROUND(409, "上一轮已结束，请刷新"),
    BAD_PHASE(409, "当前阶段不允许此操作"),
    DEADLINE_PASSED(409, "已截止，请刷新房间"),
    ALREADY_SUBMITTED(409, "已提交问卷"),
    ALREADY_VOTED(409, "已投票"),
    NOT_ELIGIBLE(403, "本轮已开始，你可从下一轮参与"),
    DISSOLVED(410, "群已解散"),
    INVALID_INPUT(422, "请检查输入格式"),
    RATE_LIMITED(429, "操作过于频繁，请稍后重试"),
    INTERNAL(500, "服务暂时不可用"),
    UPSTREAM(502, "生成失败，请稍后重试"),
    INVALID_RESULT(502, "生成失败，请稍后重试"),
    TIMEOUT(504, "生成失败，请稍后重试");

    public final int status;
    public final String message;

    ErrorCodeEnum(int status, String message) {
        this.status = status;
        this.message = message;
    }
}
