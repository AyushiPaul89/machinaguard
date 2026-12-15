package com.machinaguard.telemetry.api;

import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.machinaguard.iam.security.AuthenticatedUser;
import com.machinaguard.telemetry.api.dto.IngestReadingsRequest;
import com.machinaguard.telemetry.api.dto.IngestionResultResponse;
import com.machinaguard.telemetry.service.IngestionService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * Reading ingestion.
 *
 * <p>Both endpoints are safely repeatable. Sending the same readings twice
 * inserts nothing the second time and reports them as duplicates, so a gateway
 * that retries after a timeout, or an operator unsure whether a file uploaded,
 * cannot corrupt the trend by trying again.
 */
@RestController
@RequestMapping("/api/v1/machines/{machineId}/readings")
@Tag(name = "Ingestion", description = "Uploading and pushing sensor readings")
public class IngestionController {

    private final IngestionService ingestionService;

    public IngestionController(IngestionService ingestionService) {
        this.ingestionService = ingestionService;
    }

    @PostMapping(path = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(
            summary = "Upload a sensor CSV",
            description =
                    "Columns timestamp, sensor_code, value, and optionally quality, in any "
                            + "order. Malformed rows are skipped and reported rather than "
                            + "failing the whole file.")
    public IngestionResultResponse upload(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID machineId,
            @RequestParam("file") MultipartFile file) {
        return ingestionService.uploadCsv(
                caller.organizationId(), machineId, caller.userId(), file);
    }

    @PostMapping
    @Operation(
            summary = "Push readings as JSON",
            description = "Used by the simulator and by gateways that can speak HTTP.")
    public IngestionResultResponse ingest(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID machineId,
            @Valid @RequestBody IngestReadingsRequest request) {
        return ingestionService.ingest(
                caller.organizationId(), machineId, caller.userId(), request);
    }
}
