package com.machinaguard.iam.api;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.machinaguard.iam.api.dto.LoginRequest;
import com.machinaguard.iam.api.dto.RefreshRequest;
import com.machinaguard.iam.api.dto.TokenResponse;
import com.machinaguard.iam.api.dto.UserResponse;
import com.machinaguard.iam.security.AuthenticatedUser;
import com.machinaguard.iam.service.AuthService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Authentication")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    /** {@code SecurityRequirements} empty: this endpoint takes no bearer token. */
    @PostMapping("/login")
    @SecurityRequirements
    @Operation(summary = "Exchange credentials for tokens")
    public TokenResponse login(
            @Valid @RequestBody LoginRequest request,
            @RequestHeader(value = "User-Agent", required = false) String userAgent) {
        return authService.login(request, userAgent);
    }

    @PostMapping("/refresh")
    @SecurityRequirements
    @Operation(summary = "Rotate a refresh token for a new token pair")
    public TokenResponse refresh(
            @Valid @RequestBody RefreshRequest request,
            @RequestHeader(value = "User-Agent", required = false) String userAgent) {
        return authService.refresh(request.refreshToken(), userAgent);
    }

    @PostMapping("/logout")
    @Operation(summary = "Revoke every refresh token for the caller")
    public ResponseEntity<Void> logout(@AuthenticationPrincipal AuthenticatedUser caller) {
        authService.logout(caller.userId());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    @Operation(summary = "The authenticated user")
    public UserResponse me(@AuthenticationPrincipal AuthenticatedUser caller) {
        return authService.currentUser(caller.userId(), caller.organizationId());
    }
}
