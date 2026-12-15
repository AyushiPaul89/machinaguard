package com.machinaguard.assets.api.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import com.machinaguard.assets.domain.MachineStatus;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Size;

/**
 * Partial update. Every field is optional; a null means "leave unchanged",
 * which is why this is a PATCH rather than a PUT.
 *
 * <p>{@code assetCode} is absent on purpose. It is printed on the machine and
 * referenced in work orders and maintenance history, so renaming it would
 * silently break the link between a physical label and its records. A machine
 * with the wrong code gets decommissioned and re-registered.
 */
public record UpdateMachineRequest(
        @Size(max = 120) String name,
        UUID factoryId,
        @Size(max = 80) String manufacturer,
        @Size(max = 80) String model,
        @Size(max = 80) String serialNumber,
        LocalDate installedAt,
        MachineStatus status,
        @DecimalMin(value = "0.0", message = "cannot be negative") BigDecimal hourlyOutputValue,
        @Size(max = 120) String locationNote) {}
