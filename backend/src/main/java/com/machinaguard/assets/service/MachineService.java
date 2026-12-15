package com.machinaguard.assets.service;

import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.machinaguard.assets.api.dto.CreateMachineRequest;
import com.machinaguard.assets.api.dto.MachineResponse;
import com.machinaguard.assets.api.dto.MachineTypeResponse;
import com.machinaguard.assets.api.dto.UpdateCriticalityRequest;
import com.machinaguard.assets.api.dto.UpdateMachineRequest;
import com.machinaguard.assets.domain.Machine;
import com.machinaguard.assets.domain.MachineStatus;
import com.machinaguard.assets.domain.MachineType;
import com.machinaguard.assets.repo.MachineRepository;
import com.machinaguard.assets.repo.MachineTypeRepository;
import com.machinaguard.common.error.ConflictException;
import com.machinaguard.common.error.NotFoundException;
import com.machinaguard.tenancy.domain.Factory;
import com.machinaguard.tenancy.domain.Organization;
import com.machinaguard.tenancy.repo.FactoryRepository;
import com.machinaguard.tenancy.repo.OrganizationRepository;

/**
 * Machine registration and maintenance of the machine record itself.
 *
 * <p>Authorisation follows docs/PERMISSION_MATRIX.md rather than being invented
 * here. The split worth noting: criticality has its own method and its own
 * roles because it is a business judgement about output value, which belongs to
 * the Plant Manager, while the rest of the record is an engineering judgement
 * that belongs to Maintenance. Granting a Plant Manager full edit rights just
 * so they can mark a machine critical would be the easy shortcut and the wrong
 * model.
 *
 * <p>A machine referenced by readings, alerts or work orders is never deleted.
 * Decommissioning sets the status, which preserves the history that makes the
 * maintenance record worth keeping.
 */
@Service
@Transactional(readOnly = true)
public class MachineService {

    private final MachineRepository machines;
    private final MachineTypeRepository machineTypes;
    private final FactoryRepository factories;
    private final OrganizationRepository organizations;

    public MachineService(
            MachineRepository machines,
            MachineTypeRepository machineTypes,
            FactoryRepository factories,
            OrganizationRepository organizations) {
        this.machines = machines;
        this.machineTypes = machineTypes;
        this.factories = factories;
        this.organizations = organizations;
    }

    public Page<MachineResponse> list(UUID organizationId, UUID factoryId, Pageable pageable) {
        return machines
                .findPageScoped(organizationId, factoryId, pageable)
                .map(MachineResponse::from);
    }

    public MachineResponse get(UUID organizationId, UUID machineId) {
        return MachineResponse.from(require(organizationId, machineId));
    }

    public List<MachineTypeResponse> listTypes(UUID organizationId) {
        return machineTypes.findAvailable(organizationId).stream()
                .map(MachineTypeResponse::from)
                .toList();
    }

    @Transactional
    @PreAuthorize("hasAnyRole('ADMIN', 'MAINTENANCE_MANAGER')")
    public MachineResponse create(UUID organizationId, CreateMachineRequest request) {
        String assetCode = Machine.normaliseAssetCode(request.assetCode());

        // Checked before insert so the caller gets a 409 naming the code rather
        // than a 500 from the unique constraint. The constraint stays as the
        // real guarantee, since this check races under concurrent requests.
        if (machines.existsByOrganization_IdAndAssetCode(organizationId, assetCode)) {
            throw new ConflictException(
                    "DUPLICATE_ASSET_CODE",
                    "A machine with asset code '%s' already exists".formatted(assetCode));
        }

        Factory factory =
                factories
                        .findByIdAndOrganization_Id(request.factoryId(), organizationId)
                        .orElseThrow(() -> new NotFoundException("Factory", request.factoryId()));

        // findUsable, not findById: a tenant may use the global types and its
        // own, and must not be able to attach another tenant's custom type.
        MachineType type =
                machineTypes
                        .findUsable(request.machineTypeId(), organizationId)
                        .orElseThrow(
                                () ->
                                        new NotFoundException(
                                                "Machine type", request.machineTypeId()));

        Organization organization =
                organizations
                        .findById(organizationId)
                        .orElseThrow(() -> new NotFoundException("Organization", organizationId));

        Machine machine = new Machine(organization, factory, type, assetCode, request.name());
        machine.setManufacturer(request.manufacturer());
        machine.setModel(request.model());
        machine.setSerialNumber(request.serialNumber());
        machine.setInstalledAt(request.installedAt());
        machine.setLocationNote(request.locationNote());
        machine.setHourlyOutputValue(request.hourlyOutputValue());
        if (request.criticality() != null) {
            machine.setCriticality(request.criticality());
        }

        return MachineResponse.from(machines.save(machine));
    }

    @Transactional
    @PreAuthorize("hasAnyRole('ADMIN', 'MAINTENANCE_MANAGER')")
    public MachineResponse update(
            UUID organizationId, UUID machineId, UpdateMachineRequest request) {
        Machine machine = require(organizationId, machineId);

        if (request.name() != null) {
            machine.setName(request.name());
        }
        if (request.factoryId() != null) {
            machine.setFactory(
                    factories
                            .findByIdAndOrganization_Id(request.factoryId(), organizationId)
                            .orElseThrow(
                                    () -> new NotFoundException("Factory", request.factoryId())));
        }
        if (request.manufacturer() != null) {
            machine.setManufacturer(request.manufacturer());
        }
        if (request.model() != null) {
            machine.setModel(request.model());
        }
        if (request.serialNumber() != null) {
            machine.setSerialNumber(request.serialNumber());
        }
        if (request.installedAt() != null) {
            machine.setInstalledAt(request.installedAt());
        }
        if (request.status() != null) {
            machine.setStatus(request.status());
        }
        if (request.hourlyOutputValue() != null) {
            machine.setHourlyOutputValue(request.hourlyOutputValue());
        }
        if (request.locationNote() != null) {
            machine.setLocationNote(request.locationNote());
        }

        return MachineResponse.from(machine);
    }

    @Transactional
    @PreAuthorize("hasAnyRole('ADMIN', 'PLANT_MANAGER', 'MAINTENANCE_MANAGER')")
    public MachineResponse updateCriticality(
            UUID organizationId, UUID machineId, UpdateCriticalityRequest request) {
        Machine machine = require(organizationId, machineId);
        machine.setCriticality(request.criticality());
        return MachineResponse.from(machine);
    }

    @Transactional
    @PreAuthorize("hasAnyRole('ADMIN', 'MAINTENANCE_MANAGER')")
    public void decommission(UUID organizationId, UUID machineId) {
        Machine machine = require(organizationId, machineId);
        machine.setStatus(MachineStatus.DECOMMISSIONED);
    }

    /**
     * Scoped lookup or 404.
     *
     * <p>A machine belonging to another tenant produces 404, never 403. A 403
     * confirms the id exists, which leaks the size and identifiers of other
     * customers' estates to anyone willing to enumerate.
     */
    private Machine require(UUID organizationId, UUID machineId) {
        return machines
                .findScoped(machineId, organizationId)
                .orElseThrow(() -> new NotFoundException("Machine", machineId));
    }
}
