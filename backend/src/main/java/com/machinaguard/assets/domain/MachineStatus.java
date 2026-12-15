package com.machinaguard.assets.domain;

/** Operational state, as reported by the plant rather than inferred. */
public enum MachineStatus {
    RUNNING,
    IDLE,
    DOWN,
    UNDER_MAINTENANCE,
    DECOMMISSIONED
}
