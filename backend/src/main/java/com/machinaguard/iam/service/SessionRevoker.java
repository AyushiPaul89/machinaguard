package com.machinaguard.iam.service;

import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.machinaguard.iam.repo.RefreshTokenRepository;

/**
 * Revokes every session of a user in its own transaction.
 *
 * <p>This exists for one reason. When a replayed refresh token is detected the
 * correct response is to revoke the whole token chain and then reject the
 * request. Doing both inside one transaction does not work: the rejection is a
 * {@code RuntimeException}, so Spring rolls the transaction back and undoes the
 * revocation. The attacker is told the session is terminated while their stolen
 * token stays valid -- the defence silently cancels itself.
 *
 * <p>{@code REQUIRES_NEW} commits the revocation independently, so it survives
 * the caller's rollback. It is a separate bean because Spring's proxying
 * ignores propagation on self-invocation; calling a {@code REQUIRES_NEW} method
 * on {@code this} would quietly join the existing transaction and reintroduce
 * exactly the bug this class prevents.
 */
@Component
public class SessionRevoker {

    private final RefreshTokenRepository tokens;

    public SessionRevoker(RefreshTokenRepository tokens) {
        this.tokens = tokens;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int revokeAllForUser(UUID userId, Instant now) {
        return tokens.revokeAllForUser(userId, now);
    }
}
