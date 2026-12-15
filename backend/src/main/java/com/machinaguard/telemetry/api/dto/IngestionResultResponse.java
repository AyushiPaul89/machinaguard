package com.machinaguard.telemetry.api.dto;

import java.util.List;
import java.util.UUID;

/**
 * What happened to an upload.
 *
 * <p>{@code duplicateRows} is reported separately from rejected rows because
 * they mean opposite things. A duplicate is the system working correctly --
 * someone re-sent a file and nothing was double-counted. A rejection is data
 * that did not make it and needs fixing. Collapsing the two would make a
 * successful re-upload look like a broken one.
 */
public record IngestionResultResponse(
        UUID batchId,
        UUID machineId,
        int totalRows,
        int acceptedRows,
        int duplicateRows,
        int rejectedRows,
        String status,
        List<String> errors) {}
