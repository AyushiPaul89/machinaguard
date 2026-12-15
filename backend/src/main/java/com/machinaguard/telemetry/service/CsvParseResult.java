package com.machinaguard.telemetry.service;

import java.util.List;

/**
 * What a parse produced, including why rows were dropped.
 *
 * <p>Errors are returned rather than logged. Someone uploading a file needs to
 * see "row 412: timestamp '14/03/2026' is not ISO-8601" to fix their export;
 * a count alone tells them something is wrong and nothing about what.
 */
public record CsvParseResult(List<ReadingRow> rows, List<String> errors, int totalRows) {

    /** Capped so one malformed file cannot produce a megabyte of error text. */
    public static final int MAX_REPORTED_ERRORS = 50;
}
