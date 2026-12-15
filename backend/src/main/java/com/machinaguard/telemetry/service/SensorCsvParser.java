package com.machinaguard.telemetry.service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.machinaguard.common.error.BusinessException;

import org.springframework.http.HttpStatus;

/**
 * Parses the sensor CSV format.
 *
 * <p>Expected header, in any column order:
 * {@code timestamp, sensor_code, value} with optional {@code quality}.
 *
 * <p>Column order is read from the header rather than assumed, because the
 * files come from whatever a customer's historian exports and the order
 * differs between vendors. Assuming position is the kind of decision that
 * works on the sample file and silently mislabels every reading on the next
 * one -- temperature values stored as vibration are not detectably wrong.
 *
 * <p>Bad rows are skipped and reported, not fatal. A 50,000-row export with
 * three malformed timestamps should load 49,997 readings and say what happened
 * to the others; rejecting the file wholesale means the operator cannot get
 * their data in at all.
 */
@Component
public class SensorCsvParser {

    /** Guards against a file that would exhaust memory before it is rejected. */
    private static final int MAX_ROWS = 1_000_000;

    private static final Set<String> REQUIRED = Set.of("timestamp", "sensor_code", "value");

    public CsvParseResult parse(InputStream input) {
        List<ReadingRow> rows = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        int total = 0;

        try (BufferedReader reader =
                new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {

            String headerLine = reader.readLine();
            if (headerLine == null || headerLine.isBlank()) {
                throw new BusinessException(
                        HttpStatus.BAD_REQUEST, "EMPTY_FILE", "The file is empty");
            }

            Map<String, Integer> columns = readHeader(headerLine);

            String line;
            int lineNumber = 1;
            while ((line = reader.readLine()) != null) {
                lineNumber++;
                if (line.isBlank()) {
                    continue;
                }
                if (++total > MAX_ROWS) {
                    throw new BusinessException(
                            HttpStatus.PAYLOAD_TOO_LARGE,
                            "FILE_TOO_LARGE",
                            "More than %,d rows; split the file".formatted(MAX_ROWS));
                }

                try {
                    rows.add(parseRow(line, columns));
                } catch (IllegalArgumentException | DateTimeParseException ex) {
                    if (errors.size() < CsvParseResult.MAX_REPORTED_ERRORS) {
                        errors.add("row %d: %s".formatted(lineNumber, ex.getMessage()));
                    }
                }
            }
        } catch (IOException ex) {
            throw new BusinessException(
                    HttpStatus.BAD_REQUEST, "UNREADABLE_FILE", "The file could not be read");
        }

        return new CsvParseResult(rows, errors, total);
    }

    private Map<String, Integer> readHeader(String headerLine) {
        String[] headers = headerLine.split(",", -1);
        Map<String, Integer> columns = new HashMap<>();
        for (int index = 0; index < headers.length; index++) {
            // Tolerates a UTF-8 BOM, which Excel writes and which otherwise
            // makes the first column name unrecognisable for no visible reason.
            String name =
                    headers[index].replace("\uFEFF", "").trim().toLowerCase(Locale.ROOT);
            if (!name.isEmpty()) {
                columns.put(name, index);
            }
        }

        List<String> missing = REQUIRED.stream().filter(c -> !columns.containsKey(c)).sorted().toList();
        if (!missing.isEmpty()) {
            throw new BusinessException(
                    HttpStatus.BAD_REQUEST,
                    "MISSING_COLUMNS",
                    "Missing required column(s): %s. Found: %s"
                            .formatted(String.join(", ", missing), String.join(", ", columns.keySet())));
        }
        return columns;
    }

    private ReadingRow parseRow(String line, Map<String, Integer> columns) {
        String[] cells = line.split(",", -1);

        String timestamp = cell(cells, columns, "timestamp");
        String sensorCode = cell(cells, columns, "sensor_code");
        String rawValue = cell(cells, columns, "value");

        if (sensorCode.isBlank()) {
            throw new IllegalArgumentException("sensor_code is blank");
        }

        Instant recordedAt;
        try {
            recordedAt = Instant.parse(timestamp);
        } catch (DateTimeParseException ex) {
            throw new IllegalArgumentException(
                    "timestamp '%s' is not ISO-8601 (expected 2026-03-14T10:00:00Z)"
                            .formatted(timestamp));
        }

        double value;
        try {
            value = Double.parseDouble(rawValue);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("value '%s' is not a number".formatted(rawValue));
        }
        // NaN and infinity would propagate into every window statistic and make
        // the anomaly score NaN, which compares false against every threshold --
        // so the machine would quietly stop being evaluated rather than erroring.
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("value '%s' is not finite".formatted(rawValue));
        }

        int quality = 100;
        Integer qualityIndex = columns.get("quality");
        if (qualityIndex != null && qualityIndex < cells.length) {
            String rawQuality = cells[qualityIndex].trim();
            if (!rawQuality.isEmpty()) {
                try {
                    quality = Integer.parseInt(rawQuality);
                } catch (NumberFormatException ex) {
                    throw new IllegalArgumentException(
                            "quality '%s' is not a number".formatted(rawQuality));
                }
                if (quality < 0 || quality > 100) {
                    throw new IllegalArgumentException("quality must be between 0 and 100");
                }
            }
        }

        return new ReadingRow(sensorCode, recordedAt, value, quality);
    }

    private String cell(String[] cells, Map<String, Integer> columns, String name) {
        int index = columns.get(name);
        if (index >= cells.length) {
            throw new IllegalArgumentException("has fewer columns than the header");
        }
        return cells[index].trim();
    }
}
