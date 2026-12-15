package com.machinaguard.assets.api.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import com.machinaguard.assets.domain.Criticality;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateMachineRequest(
        @NotNull UUID factoryId,
        @NotNull UUID machineTypeId,
        @NotBlank
                @Size(max = 40)
                @Pattern(
                        regexp = "^[A-Za-z0-9][A-Za-z0-9 _-]*$",
                        message = "may contain letters, digits, spaces, hyphens and underscores")
                String assetCode,
        @NotBlank @Size(max = 120) String name,
        @Size(max = 80) String manufacturer,
        @Size(max = 80) String model,
        @Size(max = 80) String serialNumber,
        LocalDate installedAt,
        Criticality criticality,
        @DecimalMin(value = "0.0", message = "cannot be negative") BigDecimal hourlyOutputValue,
        @Size(max = 120) String locationNote) {}
