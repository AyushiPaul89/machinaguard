package com.machinaguard.telemetry.service;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.machinaguard.assets.domain.Machine;
import com.machinaguard.assets.repo.MachineRepository;
import com.machinaguard.assets.repo.SensorDefinitionRepository;
import com.machinaguard.common.error.BusinessException;
import com.machinaguard.common.error.NotFoundException;
import com.machinaguard.telemetry.api.dto.IngestReadingsRequest;
import com.machinaguard.telemetry.api.dto.IngestionResultResponse;
import com.machinaguard.telemetry.domain.IngestionBatch;
import com.machinaguard.telemetry.domain.IngestionSource;
import com.machinaguard.telemetry.repo.IngestionBatchRepository;
import com.machinaguard.telemetry.repo.SensorReadingWriter;

/**
 * Reading ingestion.
 *
 * <p>Ingestion is idempotent by construction: {@code uq_sensor_readings} makes
 * a repeated row a no-op rather than a duplicate. This matters more than it
 * first appears. Operators re-send files routinely -- a gateway retries after a
 * timeout, someone is not sure whether yesterday's upload completed -- and an
 * ingestion path that double-counts turns a harmless retry into a corrupted
 * trend, which then produces a false anomaly, a false alert and a wasted
 * callout. The duplicate count is surfaced so a re-upload reads as "already
 * had this" rather than as a failure.
 *
 * <p>Unknown sensor codes are rejected rather than stored. A typo in a header
 * would otherwise create a sensor nobody configured, with no definition, no
 * unit and no thresholds, which then never triggers anything and looks like
 * the machine is fine.
 */
@Service
public class IngestionService {

    private static final Logger log = LoggerFactory.getLogger(IngestionService.class);

    /** 25 MB of CSV is roughly a million rows; beyond that, split the file. */
    private static final long MAX_UPLOAD_BYTES = 25L * 1024 * 1024;

    private final SensorCsvParser parser;
    private final SensorReadingWriter writer;
    private final MachineRepository machines;
    private final SensorDefinitionRepository sensorDefinitions;
    private final IngestionBatchRepository batches;

    public IngestionService(
            SensorCsvParser parser,
            SensorReadingWriter writer,
            MachineRepository machines,
            SensorDefinitionRepository sensorDefinitions,
            IngestionBatchRepository batches) {
        this.parser = parser;
        this.writer = writer;
        this.machines = machines;
        this.sensorDefinitions = sensorDefinitions;
        this.batches = batches;
    }

    @Transactional
    @PreAuthorize("hasAnyRole('ADMIN', 'MAINTENANCE_MANAGER')")
    public IngestionResultResponse uploadCsv(
            UUID organizationId, UUID machineId, UUID uploadedBy, MultipartFile file) {

        if (file.isEmpty()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "EMPTY_FILE", "No file was sent");
        }
        if (file.getSize() > MAX_UPLOAD_BYTES) {
            throw new BusinessException(
                    HttpStatus.PAYLOAD_TOO_LARGE,
                    "FILE_TOO_LARGE",
                    "Files over %d MB must be split".formatted(MAX_UPLOAD_BYTES / 1024 / 1024));
        }

        Machine machine = requireMachine(organizationId, machineId);

        IngestionBatch batch =
                new IngestionBatch(
                        machine.getOrganization(), machine, IngestionSource.CSV, uploadedBy);
        batch.setFilename(file.getOriginalFilename());

        // saveAndFlush, not save. The readings are written with plain JDBC and
        // carry a foreign key to this row, but JPA defers its INSERT until the
        // transaction flushes -- so the raw statement would hit a batch_id that
        // does not exist yet and fail on sensor_readings_batch_id_fkey.
        // Anything mixing the entity manager with raw SQL in one transaction
        // has to force the write-behind out first.
        batches.saveAndFlush(batch);

        CsvParseResult parsed;
        try (InputStream input = file.getInputStream()) {
            parsed = parser.parse(input);
        } catch (IOException ex) {
            batch.fail(0, Instant.now());
            throw new BusinessException(
                    HttpStatus.BAD_REQUEST, "UNREADABLE_FILE", "The file could not be read");
        }

        return store(batch, machine, parsed.rows(), parsed.totalRows(), parsed.errors());
    }

    @Transactional
    @PreAuthorize("hasAnyRole('ADMIN', 'MAINTENANCE_MANAGER')")
    public IngestionResultResponse ingest(
            UUID organizationId, UUID machineId, UUID uploadedBy, IngestReadingsRequest request) {

        Machine machine = requireMachine(organizationId, machineId);

        // Flushed for the same reason as the CSV path: the readings reference
        // this row through a foreign key and are inserted outside JPA.
        IngestionBatch batch =
                batches.saveAndFlush(
                        new IngestionBatch(
                                machine.getOrganization(),
                                machine,
                                IngestionSource.API,
                                uploadedBy));

        List<ReadingRow> rows = new ArrayList<>(request.readings().size());
        List<String> errors = new ArrayList<>();
        int index = 0;
        for (IngestReadingsRequest.Reading reading : request.readings()) {
            index++;
            if (!Double.isFinite(reading.value())) {
                if (errors.size() < CsvParseResult.MAX_REPORTED_ERRORS) {
                    errors.add("reading %d: value is not finite".formatted(index));
                }
                continue;
            }
            rows.add(
                    new ReadingRow(
                            reading.sensorCode(),
                            reading.recordedAt(),
                            reading.value(),
                            reading.quality() == null ? 100 : reading.quality()));
        }

        return store(batch, machine, rows, request.readings().size(), errors);
    }

    private IngestionResultResponse store(
            IngestionBatch batch,
            Machine machine,
            List<ReadingRow> rows,
            int totalRows,
            List<String> parseErrors) {

        List<String> errors = new ArrayList<>(parseErrors);
        List<ReadingRow> accepted = new ArrayList<>(rows.size());

        for (ReadingRow row : rows) {
            if (!sensorDefinitions.existsByCode(row.sensorCode())) {
                if (errors.size() < CsvParseResult.MAX_REPORTED_ERRORS) {
                    errors.add(
                            "unknown sensor_code '%s' -- register it before uploading"
                                    .formatted(row.sensorCode()));
                }
                continue;
            }
            accepted.add(row);
        }

        int inserted =
                accepted.isEmpty()
                        ? 0
                        : writer.insertIgnoringDuplicates(
                                machine.getId(), batch.getId(), accepted);

        // Anything accepted but not inserted already existed. That is the
        // unique constraint doing its job, not an error.
        int duplicates = accepted.size() - inserted;
        int rejected = totalRows - accepted.size();

        batch.complete(totalRows, accepted.size(), rejected, Instant.now());

        log.info(
                "Ingested {} rows for machine {} ({} new, {} duplicate, {} rejected)",
                totalRows,
                machine.getAssetCode(),
                inserted,
                duplicates,
                rejected);

        return new IngestionResultResponse(
                batch.getId(),
                machine.getId(),
                totalRows,
                inserted,
                duplicates,
                rejected,
                batch.getStatus().name(),
                errors);
    }

    private Machine requireMachine(UUID organizationId, UUID machineId) {
        return machines
                .findScoped(machineId, organizationId)
                .orElseThrow(() -> new NotFoundException("Machine", machineId));
    }
}
