package com.machinaguard.telemetry.api;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.machinaguard.iam.security.AuthenticatedUser;
import com.machinaguard.telemetry.api.dto.LatestReadingResponse;
import com.machinaguard.telemetry.api.dto.ReadingPointResponse;
import com.machinaguard.telemetry.service.ReadingQueryService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** Reading queries that feed the dashboard. Readable by every role. */
@RestController
@RequestMapping("/api/v1/machines/{machineId}")
@Tag(name = "Sensor data", description = "Current values and trends")
public class ReadingQueryController {

    private static final Duration DEFAULT_WINDOW = Duration.ofHours(24);

    private final ReadingQueryService readings;

    public ReadingQueryController(ReadingQueryService readings) {
        this.readings = readings;
    }

    @GetMapping("/latest")
    @Operation(summary = "Latest value for each enabled sensor")
    public List<LatestReadingResponse> latest(
            @AuthenticationPrincipal AuthenticatedUser caller, @PathVariable UUID machineId) {
        return readings.latestPerSensor(caller.organizationId(), machineId);
    }

    @GetMapping("/trend")
    @Operation(summary = "One sensor's readings over a time range, oldest first")
    public List<ReadingPointResponse> trend(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID machineId,
            @RequestParam String sensorCode,
            @RequestParam(required = false)
                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
                    Instant from,
            @RequestParam(required = false)
                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
                    Instant to) {
        Instant end = to == null ? Instant.now() : to;
        Instant start = from == null ? end.minus(DEFAULT_WINDOW) : from;
        return readings.trend(caller.organizationId(), machineId, sensorCode, start, end);
    }
}
