package com.howtosay.business.common.utils;

import com.howtosay.business.common.error.BusinessException;
import com.howtosay.business.common.error.ErrorCodeEnum;

public final class TextUtils {
    private TextUtils() {}

    public static String trim(String value) {
        if (value == null) return null;
        int start = 0, end = value.length();
        while (start < end && space(value.codePointAt(start))) start += Character.charCount(value.codePointAt(start));
        while (start < end && space(value.codePointBefore(end))) end -= Character.charCount(value.codePointBefore(end));
        return value.substring(start, end);
    }

    private static boolean space(int codePoint) {
        return Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint) || codePoint == 0x85;
    }

    public static String normalizeLines(String value) {
        return value == null ? null : trim(value.replace("\r\n", "\n").replace('\r', '\n'));
    }

    public static String requireLength(String field, String value, int min, int max) {
        if (value == null || value.codePointCount(0, value.length()) < min) {
            throw new BusinessException(ErrorCodeEnum.INVALID_INPUT, field, "请至少填写 " + min + " 字");
        }
        int excess = value.codePointCount(0, value.length()) - max;
        if (excess > 0) {
            throw new BusinessException(ErrorCodeEnum.INVALID_INPUT, field,
                    "最多 " + max + " 字，请删减 " + excess + " 字");
        }
        return value;
    }
}
