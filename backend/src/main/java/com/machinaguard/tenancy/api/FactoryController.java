package com.machinaguard.tenancy.api;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.machinaguard.tenancy.api.dto.CreateFactoryRequest;
import com.machinaguard.tenancy.api.dto.FactoryResponse;
import com.machinaguard.tenancy.service.FactoryService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * Factory endpoints.
 *
 * <p>TODO(Phase 5): {@code organizationId} currently arrives as a query
 * parameter, which is trivially forgeable. It is replaced by the authenticated
 * principal's organization as soon as authentication exists. Until then these
 * endpoints are reachable only with an authenticated request, and no
 * authentication mechanism is configured -- so in practice nothing can call
 * them yet. That is intentional for this phase.
 */
@RestController
@RequestMapping("/api/v1/factories")
@Tag(name = "Factories", description = "Plants belonging to an organization")
public class FactoryController {

    private final FactoryService factoryService;

    public FactoryController(FactoryService factoryService) {
        this.factoryService = factoryService;
    }

    @GetMapping
    @Operation(summary = "List factories")
    public List<FactoryResponse> list(@RequestParam UUID organizationId) {
        return factoryService.list(organizationId);
    }

    @GetMapping("/{factoryId}")
    @Operation(summary = "Get one factory")
    public FactoryResponse get(
            @RequestParam UUID organizationId, @PathVariable UUID factoryId) {
        return factoryService.get(organizationId, factoryId);
    }

    @PostMapping
    @Operation(summary = "Create a factory")
    public ResponseEntity<FactoryResponse> create(
            @RequestParam UUID organizationId, @Valid @RequestBody CreateFactoryRequest request) {
        FactoryResponse created = factoryService.create(organizationId, request);
        return ResponseEntity.created(URI.create("/api/v1/factories/" + created.id()))
                .body(created);
    }
}
