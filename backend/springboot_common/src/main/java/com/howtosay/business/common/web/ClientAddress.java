package com.howtosay.business.common.web;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Collections;
import java.util.Set;

public final class ClientAddress {
    private static final Set<String> LOOPBACK = Set.of("127.0.0.1", "::1", "0:0:0:0:0:0:0:1");

    private ClientAddress() {}

    /** The local Vite proxy MUST overwrite this header using the socket peer for every request. */
    public static String source(HttpServletRequest request) {
        String peer = request.getRemoteAddr();
        if (!LOOPBACK.contains(peer)) return peer;
        var headers = Collections.list(request.getHeaders("X-HTS-Source"));
        if (headers.size() != 1 || !headers.getFirst().matches("[a-fA-F0-9:.]{2,45}")) return peer;
        return headers.getFirst();
    }
}
