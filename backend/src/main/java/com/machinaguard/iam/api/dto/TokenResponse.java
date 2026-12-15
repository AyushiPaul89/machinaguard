package com.machinaguard.iam.api.dto;

/**
 * Issued credentials.
 *
 * <p>{@code expiresInSeconds} lets the client refresh proactively instead of
 * waiting for a 401 and retrying, which would make every expiry visible to the
 * user as a stalled request.
 */
public record TokenResponse(
        String accessToken,
        String refreshToken,
        String tokenType,
        long expiresInSeconds,
        UserResponse user) {

    public static TokenResponse of(
            String accessToken, String refreshToken, long expiresInSeconds, UserResponse user) {
        return new TokenResponse(accessToken, refreshToken, "Bearer", expiresInSeconds, user);
    }

    @Override
    public String toString() {
        return "TokenResponse[user=%s]".formatted(user);
    }
}
