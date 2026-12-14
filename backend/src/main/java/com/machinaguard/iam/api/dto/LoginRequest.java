package com.machinaguard.iam.api.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LoginRequest(
        @NotBlank @Email @Size(max = 255) String email,
        @NotBlank @Size(max = 200) String password) {

    /** Keeps the password out of logs if this record is ever printed. */
    @Override
    public String toString() {
        return "LoginRequest[email=%s]".formatted(email);
    }
}
