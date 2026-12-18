package com.howtosay.business.infrastructure.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.howtosay.business.common.api.ErrorResponse;
import com.howtosay.business.common.error.ErrorCodeEnum;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Base64;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {
    @Bean
    SecretKey jwtKey(@Value("${JWT_SECRET}") String secret, @Value("${ANSWER_REUSE_KEY}") String reuse) {
        byte[] key = Base64.getDecoder().decode(secret);
        byte[] other = Base64.getDecoder().decode(reuse);
        if (key.length != 32 || other.length != 32 || java.util.Arrays.equals(key, other)) {
            throw new IllegalArgumentException("JWT_SECRET and ANSWER_REUSE_KEY require separate 32-byte keys");
        }
        return new SecretKeySpec(key, "HmacSHA256");
    }

    @Bean
    JwtEncoder encoder(SecretKey key) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(key));
    }

    @Bean
    JwtDecoder decoder(SecretKey key) {
        var decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer("howtosay"));
        return decoder;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8();
    }

    @Bean
    SecurityFilterChain api(HttpSecurity http, ObjectMapper json, JwtDecoder decoder) throws Exception {
        AuthenticationEntryPoint unauthorized = (req, res, ex) -> writeError(json, res, ErrorCodeEnum.UNAUTHORIZED);
        return http.csrf(c -> c.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(c -> c.disable())
                .authorizeHttpRequests(a -> a
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/register", "/api/v1/auth/login").permitAll()
                        .anyRequest().authenticated())
                .headers(h -> h.addHeaderWriter((req, res) -> res.setHeader("Cache-Control", "no-store")))
                .exceptionHandling(e -> e.authenticationEntryPoint(unauthorized)
                        .accessDeniedHandler((req, res, ex) -> writeError(json, res, ErrorCodeEnum.FORBIDDEN)))
                .oauth2ResourceServer(o -> o.jwt(j -> j.decoder(decoder)).authenticationEntryPoint(unauthorized))
                .build();
    }

    private static void writeError(ObjectMapper json, HttpServletResponse res, ErrorCodeEnum code) throws IOException {
        res.setStatus(code.status);
        res.setContentType("application/json;charset=UTF-8");
        json.writeValue(res.getOutputStream(), new ErrorResponse(code));
    }
}
