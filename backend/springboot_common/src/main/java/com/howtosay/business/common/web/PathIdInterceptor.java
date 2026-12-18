package com.howtosay.business.common.web;

import com.howtosay.business.common.utils.TextUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

public class PathIdInterceptor implements HandlerInterceptor {
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE) instanceof Map<?, ?> fields) {
            fields.forEach((name, value) -> {
                if (name.toString().endsWith("_id")) TextUtils.requireLength(name.toString(), value.toString(), 1, 64);
            });
        }
        return true;
    }
}
