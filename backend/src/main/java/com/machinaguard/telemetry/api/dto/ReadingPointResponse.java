package com.machinaguard.telemetry.api.dto;

import java.time.Instant;

/** One point on a trend chart. */
public record ReadingPointResponse(Instant recordedAt, Double value) {}
