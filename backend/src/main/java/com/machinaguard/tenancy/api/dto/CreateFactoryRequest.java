package com.machinaguard.tenancy.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Write model for creating a factory.
 *
 * <p>Separate from the entity on purpose. Binding requests straight onto
 * entities lets a caller set any field the entity exposes -- including
 * {@code organizationId}, which would be a cross-tenant write.
 */
public record CreateFactoryRequest(
        @NotBlank @Size(max = 40)
                @Pattern(
                        regexp = "^[A-Z0-9][A-Z0-9-]*$",
                        message = "must be uppercase letters, digits and hyphens")
                String code,
        @NotBlank @Size(max = 150) String name,
        @Size(max = 255) String location,
        @Size(max = 60) String timezone) {}
