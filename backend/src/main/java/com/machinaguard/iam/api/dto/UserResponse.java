package com.machinaguard.iam.api.dto;

import java.util.UUID;

import com.machinaguard.iam.domain.Role;
import com.machinaguard.iam.domain.User;

public record UserResponse(
        UUID id,
        String email,
        String fullName,
        Role role,
        UUID organizationId,
        UUID defaultFactoryId) {

    public static UserResponse from(User user) {
        return new UserResponse(
                user.getId(),
                user.getEmail(),
                user.getFullName(),
                user.getRole(),
                user.getOrganizationId(),
                user.getDefaultFactoryId());
    }
}
