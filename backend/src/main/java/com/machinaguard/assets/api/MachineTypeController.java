package com.machinaguard.assets.api;

import java.util.List;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.machinaguard.assets.api.dto.MachineTypeResponse;
import com.machinaguard.assets.service.MachineService;
import com.machinaguard.iam.security.AuthenticatedUser;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/machine-types")
@Tag(name = "Machine types", description = "Equipment classes available to the caller")
public class MachineTypeController {

    private final MachineService machineService;

    public MachineTypeController(MachineService machineService) {
        this.machineService = machineService;
    }

    @GetMapping
    @Operation(summary = "List the globally seeded types plus this organization's own")
    public List<MachineTypeResponse> list(@AuthenticationPrincipal AuthenticatedUser caller) {
        return machineService.listTypes(caller.organizationId());
    }
}
