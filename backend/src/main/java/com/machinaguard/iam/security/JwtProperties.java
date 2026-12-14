package com.machinaguard.iam.security;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * JWT settings.
 *
 * <p>{@code secret} is validated for length at binding time. HS256 requires at
 * least 256 bits of key material; a shorter secret makes JJWT throw at the
 * first token signing, which would otherwise surface as a confusing 500 on the
 * login endpoint rather than a clear startup failure.
 */
@ConfigurationProperties(prefix = "machinaguard.jwt")
public record JwtProperties(
        @NotBlank
                @Size(min = 32, message = "must be at least 32 characters (256 bits) for HS256")
                String secret,
        Duration accessTokenTtl,
        Duration refreshTokenTtl,
        String issuer) {

    public JwtProperties {
        // Short access token, long refresh token. A leaked access token is
        // useful for minutes; a leaked refresh token is detectable and
        // revocable because it is stored server-side.
        accessTokenTtl = accessTokenTtl == null ? Duration.ofMinutes(15) : accessTokenTtl;
        refreshTokenTtl = refreshTokenTtl == null ? Duration.ofDays(7) : refreshTokenTtl;
        issuer = issuer == null || issuer.isBlank() ? "machinaguard" : issuer;
    }
}
