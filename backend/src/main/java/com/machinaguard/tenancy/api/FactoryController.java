package com.machinaguard.tenancy.api;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.machinaguard.iam.security.AuthenticatedUser;
import com.machinaguard.tenancy.api.dto.CreateFactoryRequest;
import com.machinaguard.tenancy.api.dto.FactoryResponse;
import com.machinaguard.tenancy.service.FactoryService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * Factory endpoints.
 *
 * <p>The organization comes from the authenticated principal's signed token.
 * It is never read from a request parameter, which a caller could set to any
 * value and thereby read another tenant's data.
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
    @Operation(summary = "List factories in the caller's organization")
    public List<FactoryResponse> list(@AuthenticationPrincipal AuthenticatedUser caller) {
        return factoryService.list(caller.organizationId());
    }

    @GetMapping("/{factoryId}")
    @Operation(summary = "Get one factory")
    public FactoryResponse get(
            @AuthenticationPrincipal AuthenticatedUser caller, @PathVariable UUID factoryId) {
        return factoryService.get(caller.organizationId(), factoryId);
    }

    @PostMapping
    @Operation(summary = "Create a factory")
    public ResponseEntity<FactoryResponse> create(
            @AuthenticationPrincipal AuthenticatedUser caller,
            @Valid @RequestBody CreateFactoryRequest request) {
        FactoryResponse created = factoryService.create(caller.organizationId(), request);
        return ResponseEntity.created(URI.create("/api/v1/factories/" + created.id()))
                .body(created);
    }
}
