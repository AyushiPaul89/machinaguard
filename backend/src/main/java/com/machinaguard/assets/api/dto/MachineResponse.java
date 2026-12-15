package com.machinaguard.assets.api.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import com.machinaguard.assets.domain.Machine;

public record MachineResponse(
        UUID id,
        String assetCode,
        String name,
        UUID factoryId,
        String factoryName,
        UUID machineTypeId,
        String machineTypeCode,
        String manufacturer,
        String model,
        String serialNumber,
        LocalDate installedAt,
        String criticality,
        String status,
        BigDecimal hourlyOutputValue,
        String locationNote,
        Instant createdAt) {

    public static MachineResponse from(Machine machine) {
        return new MachineResponse(
                machine.getId(),
                machine.getAssetCode(),
                machine.getName(),
                machine.getFactory().getId(),
                machine.getFactory().getName(),
                machine.getMachineType().getId(),
                machine.getMachineType().getCode(),
                machine.getManufacturer(),
                machine.getModel(),
                machine.getSerialNumber(),
                machine.getInstalledAt(),
                machine.getCriticality().name(),
                machine.getStatus().name(),
                machine.getHourlyOutputValue(),
                machine.getLocationNote(),
                machine.getCreatedAt());
    }
}
