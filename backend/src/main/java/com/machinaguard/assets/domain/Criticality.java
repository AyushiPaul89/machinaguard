package com.machinaguard.assets.domain;

/**
 * How much it matters when this machine stops.
 *
 * <p>Feeds the health score and the maintenance priority: an anomaly on a
 * CRITICAL bottleneck machine should outrank a worse anomaly on a spare.
 */
public enum Criticality {
    LOW,
    MEDIUM,
    HIGH,
    CRITICAL
}
