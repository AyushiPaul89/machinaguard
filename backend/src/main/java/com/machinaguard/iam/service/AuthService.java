package com.machinaguard.iam.service;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.machinaguard.common.error.BusinessException;
import com.machinaguard.iam.api.dto.LoginRequest;
import com.machinaguard.iam.api.dto.TokenResponse;
import com.machinaguard.iam.api.dto.UserResponse;
import com.machinaguard.iam.domain.User;
import com.machinaguard.iam.repo.UserRepository;
import com.machinaguard.iam.security.JwtService;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    /**
     * A valid BCrypt hash of a value no one knows, used to equalise response
     * time when the email does not exist. Without it, "unknown email" returns
     * in microseconds while "wrong password" takes ~250ms, which lets anyone
     * enumerate registered addresses by timing alone.
     */
    private static final String DUMMY_HASH =
            "$2a$12$C6UzMDM.H6dfI/f/IKcEe.Ci7dKJjNVPmC8ZOLJ.KPjmEkGuVDpvO";

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokens;

    public AuthService(
            UserRepository users,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            RefreshTokenService refreshTokens) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.refreshTokens = refreshTokens;
    }

    @Transactional
    public TokenResponse login(LoginRequest request, String userAgent) {
        Instant now = Instant.now();
        Optional<User> found =
                users.findByEmailWithOrganization(User.normaliseEmail(request.email()));

        // Always perform a hash comparison, even when the account does not
        // exist, so the two paths cost the same.
        String hash = found.map(User::getPasswordHash).orElse(DUMMY_HASH);
        boolean passwordMatches = passwordEncoder.matches(request.password(), hash);

        if (found.isEmpty() || !passwordMatches) {
            log.info("Failed login attempt for {}", request.email());
            throw invalidCredentials();
        }

        User user = found.get();
        if (!user.canAuthenticate()) {
            // Same message and status as bad credentials. Saying "your account
            // is disabled" confirms the address is registered.
            log.info("Login attempt on {} account: {}", user.getStatus(), user.getId());
            throw invalidCredentials();
        }

        user.recordLogin(now);
        var issued = refreshTokens.issue(user, userAgent, now);

        return TokenResponse.of(
                jwtService.issueAccessToken(user, now),
                issued.rawToken(),
                jwtService.accessTokenTtl().toSeconds(),
                UserResponse.from(user));
    }

    @Transactional
    public TokenResponse refresh(String refreshToken, String userAgent) {
        Instant now = Instant.now();
        var rotated = refreshTokens.rotate(refreshToken, userAgent, now);
        User user = rotated.stored().getUser();

        return TokenResponse.of(
                jwtService.issueAccessToken(user, now),
                rotated.rawToken(),
                jwtService.accessTokenTtl().toSeconds(),
                UserResponse.from(user));
    }

    @Transactional
    public void logout(UUID userId) {
        refreshTokens.revokeAllForUser(userId, Instant.now());
    }

    @Transactional(readOnly = true)
    public UserResponse currentUser(UUID userId, UUID organizationId) {
        return users.findByIdAndOrganization_Id(userId, organizationId)
                .map(UserResponse::from)
                .orElseThrow(
                        () ->
                                new BusinessException(
                                        HttpStatus.UNAUTHORIZED,
                                        "UNKNOWN_PRINCIPAL",
                                        "The authenticated user no longer exists"));
    }

    private BusinessException invalidCredentials() {
        return new BusinessException(
                HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Email or password is incorrect");
    }
}
