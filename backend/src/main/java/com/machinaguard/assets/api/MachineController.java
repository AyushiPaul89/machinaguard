package com.machinaguard.assets.api;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.machinaguard.assets.api.dto.CreateMachineRequest;
import com.machinaguard.assets.api.dto.MachineResponse;
import com.machinaguard.assets.api.dto.UpdateCriticalityRequest;
import com.machinaguard.assets.api.dto.UpdateMachineRequest;
import com.machinaguard.assets.service.MachineService;
import com.machinaguard.common.web.PageResponse;
import com.machinaguard.iam.security.AuthenticatedUser;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * Machine endpoints.
 *
 * <p>The organization always comes from the signed token, never from a request
 * parameter, so a caller cannot read another tenant's estate by changing a
 * query string.
 */
@RestController
@RequestMapping("/api/v1/machines")
@Tag(name = "Machines", description = "Monitored equipment")
public class MachineController {

    /** Caps an unbounded page size: a caller asking for 10,000 rows should not get them. */
    private static final int MAX_PAGE_SIZE = 100;

    private final MachineService machineService;

    public MachineController(MachineService machineService) {
        this.machineService = machineService;
    }

    @GetMapping
    @Operation(summary = "List machines, newest asset code first, optionally filtered by factory")
    public PageResponse<MachineResponse> list(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @RequestParam(required = false) UUID factoryId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        Page<MachineResponse> result =
                machineService.list(
                        caller.organizationId(),
                        factoryId,
                        PageRequest.of(
                                Math.max(page, 0),
                                Math.clamp(size, 1, MAX_PAGE_SIZE),
                                Sort.by("assetCode").ascending()));
        return PageResponse.of(result, machine -> machine);
    }

    @GetMapping("/{machineId}")
    @Operation(summary = "Get one machine")
    public MachineResponse get(
            @AuthenticationPrincipal AuthenticatedUser caller, @PathVariable UUID machineId) {
        return machineService.get(caller.organizationId(), machineId);
    }

    @PostMapping
    @Operation(summary = "Register a machine")
    public ResponseEntity<MachineResponse> create(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @Valid @RequestBody CreateMachineRequest request) {
        MachineResponse created = machineService.create(caller.organizationId(), request);
        return ResponseEntity.created(URI.create("/api/v1/machines/" + created.id())).body(created);
    }

    @PatchMapping("/{machineId}")
    @Operation(summary = "Update a machine record")
    public MachineResponse update(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID machineId,
            @Valid @RequestBody UpdateMachineRequest request) {
        return machineService.update(caller.organizationId(), machineId, request);
    }

    @PatchMapping("/{machineId}/criticality")
    @Operation(
            summary = "Set how much this machine matters to output",
            description =
                    "Separate from the general update because criticality is a business "
                            + "judgement the Plant Manager owns, while the rest of the record is "
                            + "an engineering one owned by Maintenance.")
    public MachineResponse updateCriticality(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID machineId,
            @Valid @RequestBody UpdateCriticalityRequest request) {
        return machineService.updateCriticality(caller.organizationId(), machineId, request);
    }

    @DeleteMapping("/{machineId}")
    @Operation(
            summary = "Decommission a machine",
            description =
                    "Sets the status to DECOMMISSIONED. The row is never deleted: readings, "
                            + "alerts and maintenance history reference it, and that history is "
                            + "the point of keeping the record.")
    public ResponseEntity<Void> decommission(
            @AuthenticationPrincipal AuthenticatedUser caller, @PathVariable UUID machineId) {
        machineService.decommission(caller.organizationId(), machineId);
        return ResponseEntity.noContent().build();
    }
}
