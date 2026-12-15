package com.machinaguard.assets.api.dto;

import java.util.UUID;

import com.machinaguard.assets.domain.MachineType;

public record MachineTypeResponse(
        UUID id, String code, String name, String description, boolean global) {

    public static MachineTypeResponse from(MachineType type) {
        return new MachineTypeResponse(
                type.getId(), type.getCode(), type.getName(), type.getDescription(),
                type.isGlobal());
    }
}
