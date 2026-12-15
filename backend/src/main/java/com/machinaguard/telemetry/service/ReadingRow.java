package com.machinaguard.telemetry.service;

import java.time.Instant;

/** One parsed, validated reading on its way to the database. */
public record ReadingRow(String sensorCode, Instant recordedAt, double value, int quality) {

    public ReadingRow {
        sensorCode = sensorCode == null ? null : sensorCode.trim().toUpperCase(java.util.Locale.ROOT);
    }
}
