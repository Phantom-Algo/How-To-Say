package com.howtosay.business.infrastructure.security;

import java.time.Instant;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Component;

@Component
public record SessionTokens(JwtEncoder encoder) {
    public String issue(String userId, Instant issuedAt, Instant expiresAt) {
        var claims = JwtClaimsSet.builder().issuer("howtosay").subject(userId)
                .issuedAt(issuedAt).expiresAt(expiresAt).build();
        var header = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
