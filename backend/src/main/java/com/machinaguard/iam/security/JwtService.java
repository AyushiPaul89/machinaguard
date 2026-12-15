package com.machinaguard.iam.security;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

import javax.crypto.SecretKey;

import org.springframework.stereotype.Service;

import com.machinaguard.iam.domain.Role;
import com.machinaguard.iam.domain.User;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

/** Issues and verifies access tokens. */
@Service
public class JwtService {

    private static final String CLAIM_ORGANIZATION = "org";
    private static final String CLAIM_ROLE = "role";
    private static final String CLAIM_NAME = "name";

    private final JwtProperties properties;
    private final SecretKey key;

    public JwtService(JwtProperties properties) {
        this.properties = properties;
        this.key = Keys.hmacShaKeyFor(properties.secret().getBytes(StandardCharsets.UTF_8));
    }

    public String issueAccessToken(User user, Instant now) {
        return Jwts.builder()
                .issuer(properties.issuer())
                .subject(user.getId().toString())
                .claim(CLAIM_ORGANIZATION, user.getOrganizationId().toString())
                .claim(CLAIM_ROLE, user.getRole().name())
                .claim(CLAIM_NAME, user.getFullName())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(properties.accessTokenTtl())))
                .signWith(key)
                .compact();
    }

    /**
     * Parses and verifies a token.
     *
     * @return the caller, or empty if the token is absent, malformed, expired,
     *     or signed with the wrong key. Deliberately does not distinguish
     *     between those cases to the caller -- the client gets 401 either way,
     *     and telling an attacker <em>why</em> verification failed helps them.
     */
    public java.util.Optional<AuthenticatedUser> verify(String token) {
        try {
            Claims claims =
                    Jwts.parser()
                            .verifyWith(key)
                            .requireIssuer(properties.issuer())
                            .build()
                            .parseSignedClaims(token)
                            .getPayload();

            return java.util.Optional.of(
                    new AuthenticatedUser(
                            UUID.fromString(claims.getSubject()),
                            UUID.fromString(claims.get(CLAIM_ORGANIZATION, String.class)),
                            null,
                            Role.valueOf(claims.get(CLAIM_ROLE, String.class)),
                            claims.get(CLAIM_NAME, String.class)));
        } catch (JwtException | IllegalArgumentException ex) {
            return java.util.Optional.empty();
        }
    }

    public java.time.Duration accessTokenTtl() {
        return properties.accessTokenTtl();
    }
}
