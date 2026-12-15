package com.machinaguard.telemetry.api.dto;

import java.time.Instant;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** JSON push, used by the simulator and by any gateway that can speak HTTP. */
public record IngestReadingsRequest(
        @NotNull @Size(min = 1, max = 10_000) @Valid List<Reading> readings) {

    public record Reading(
            @NotBlank @Size(max = 40) String sensorCode,
            @NotNull Instant recordedAt,
            @NotNull Double value,
            @Min(0) @Max(100) Integer quality) {}
}
