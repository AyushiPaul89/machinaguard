package com.machinaguard.telemetry.api.dto;

import java.time.Instant;

/** The most recent value for one sensor, for the machine detail tiles. */
public record LatestReadingResponse(
        String sensorCode, String displayName, String unit, Double value, Instant recordedAt) {}
