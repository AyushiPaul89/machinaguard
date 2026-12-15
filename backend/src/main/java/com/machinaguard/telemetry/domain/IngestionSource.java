package com.machinaguard.telemetry.domain;

/** Where a batch of readings came from. */
public enum IngestionSource {
    CSV,
    API,
    SIMULATOR
}
