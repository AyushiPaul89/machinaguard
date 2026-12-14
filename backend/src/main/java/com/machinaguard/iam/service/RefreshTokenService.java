package com.machinaguard.iam.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.machinaguard.common.error.BusinessException;
import com.machinaguard.iam.domain.RefreshToken;
import com.machinaguard.iam.domain.User;
import com.machinaguard.iam.repo.RefreshTokenRepository;
import com.machinaguard.iam.security.JwtProperties;

/**
 * Refresh token issuance and rotation.
 *
 * <p>Every refresh rotates: the presented token is revoked and a new one is
 * issued. Rotation is what makes theft detectable -- a stolen token can be used
 * at most once, and the next use by either party presents an already-revoked
 * token.
 */
@Service
public class RefreshTokenService {

    private static final Logger log = LoggerFactory.getLogger(RefreshTokenService.class);

    private final RefreshTokenRepository tokens;
    private final SessionRevoker revoker;
    private final JwtProperties properties;
    private final SecureRandom random = new SecureRandom();

    public RefreshTokenService(
            RefreshTokenRepository tokens, SessionRevoker revoker, JwtProperties properties) {
        this.tokens = tokens;
        this.revoker = revoker;
        this.properties = properties;
    }

    /** The raw token handed to the client, paired with the row that stores its hash. */
    public record Issued(String rawToken, RefreshToken stored) {}

    @Transactional
    public Issued issue(User user, String userAgent, Instant now) {
        byte[] bytes = new byte[32]; // 256 bits
        random.nextBytes(bytes);
        String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);

        RefreshToken stored =
                new RefreshToken(
                        user, hash(raw), now.plus(properties.refreshTokenTtl()), userAgent);
        return new Issued(raw, tokens.save(stored));
    }

    /**
     * Exchanges a refresh token for a new one.
     *
     * <p>If the presented token exists but was already revoked, it has been
     * replayed. Either it was stolen and used by an attacker, or it was stolen
     * after legitimate use. There is no way to tell which party is which, so
     * the safe response is to revoke the entire family and force
     * re-authentication.
     */
    @Transactional
    public Issued rotate(String rawToken, String userAgent, Instant now) {
        RefreshToken presented =
                tokens.findByTokenHash(hash(rawToken))
                        .orElseThrow(
                                () ->
                                        new BusinessException(
                                                HttpStatus.UNAUTHORIZED,
                                                "INVALID_REFRESH_TOKEN",
                                                "Refresh token is not valid"));

        if (presented.isRevoked()) {
            log.warn(
                    "Replayed refresh token for user {} -- revoking all sessions",
                    presented.getUser().getId());
            revoker.revokeAllForUser(presented.getUser().getId(), now);
            throw new BusinessException(
                    HttpStatus.UNAUTHORIZED,
                    "REFRESH_TOKEN_REUSED",
                    "This session has been terminated. Please sign in again.");
        }

        if (!presented.isUsable(now)) {
            throw new BusinessException(
                    HttpStatus.UNAUTHORIZED, "REFRESH_TOKEN_EXPIRED", "Refresh token has expired");
        }

        User user = presented.getUser();
        if (!user.canAuthenticate()) {
            revoker.revokeAllForUser(user.getId(), now);
            throw new BusinessException(
                    HttpStatus.UNAUTHORIZED, "ACCOUNT_DISABLED", "This account is not active");
        }

        Issued replacement = issue(user, userAgent, now);
        presented.revoke(now);
        presented.setReplacedBy(replacement.stored().getId());
        return replacement;
    }

    @Transactional
    public void revokeAllForUser(UUID userId, Instant now) {
        tokens.revokeAllForUser(userId, now);
    }

    /**
     * SHA-256, not BCrypt.
     *
     * <p>The token is 256 bits from a CSPRNG, so there is no low-entropy input
     * to brute-force and no benefit from a slow hash -- only the cost, paid on
     * every refresh. Hashing at all is what stops read access to the database
     * from yielding usable credentials.
     */
    private String hash(String rawToken) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(rawToken.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is required but unavailable", ex);
        }
    }
}
