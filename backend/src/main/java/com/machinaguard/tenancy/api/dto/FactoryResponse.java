package com.machinaguard.tenancy.api.dto;

import java.time.Instant;
import java.util.UUID;

import com.machinaguard.tenancy.domain.Factory;

/** Read model for a factory. */
public record FactoryResponse(
        UUID id,
        String code,
        String name,
        String location,
        String timezone,
        Instant createdAt) {

    public static FactoryResponse from(Factory factory) {
        return new FactoryResponse(
                factory.getId(),
                factory.getCode(),
                factory.getName(),
                factory.getLocation(),
                factory.getTimezone(),
                factory.getCreatedAt());
    }
}
