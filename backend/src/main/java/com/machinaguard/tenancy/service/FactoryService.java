package com.machinaguard.tenancy.service;

import java.util.List;
import java.util.UUID;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.machinaguard.common.error.ConflictException;
import com.machinaguard.common.error.NotFoundException;
import com.machinaguard.tenancy.api.dto.CreateFactoryRequest;
import com.machinaguard.tenancy.api.dto.FactoryResponse;
import com.machinaguard.tenancy.domain.Factory;
import com.machinaguard.tenancy.domain.Organization;
import com.machinaguard.tenancy.repo.FactoryRepository;
import com.machinaguard.tenancy.repo.OrganizationRepository;

/**
 * Factory operations.
 *
 * <p>The organization id is an explicit parameter rather than something read
 * from a thread local inside the service. It is more verbose, but it makes
 * tenant scoping visible in every signature and testable without a security
 * context.
 */
@Service
@Transactional(readOnly = true)
public class FactoryService {

    private final FactoryRepository factories;
    private final OrganizationRepository organizations;

    public FactoryService(FactoryRepository factories, OrganizationRepository organizations) {
        this.factories = factories;
        this.organizations = organizations;
    }

    public List<FactoryResponse> list(UUID organizationId) {
        return factories.findAllByOrganization_IdOrderByNameAsc(organizationId).stream()
                .map(FactoryResponse::from)
                .toList();
    }

    public FactoryResponse get(UUID organizationId, UUID factoryId) {
        return factories
                .findByIdAndOrganization_Id(factoryId, organizationId)
                .map(FactoryResponse::from)
                .orElseThrow(() -> new NotFoundException("Factory", factoryId));
    }

    @Transactional
    @PreAuthorize("hasRole('ADMIN')")
    public FactoryResponse create(UUID organizationId, CreateFactoryRequest request) {
        if (factories.existsByOrganization_IdAndCode(organizationId, request.code())) {
            throw new ConflictException(
                    "DUPLICATE_FACTORY_CODE",
                    "A factory with code '%s' already exists".formatted(request.code()));
        }

        Organization organization =
                organizations
                        .findById(organizationId)
                        .orElseThrow(() -> new NotFoundException("Organization", organizationId));

        Factory factory = new Factory(organization, request.code(), request.name());
        factory.setLocation(request.location());
        if (request.timezone() != null && !request.timezone().isBlank()) {
            factory.setTimezone(request.timezone());
        }
        return FactoryResponse.from(factories.save(factory));
    }
}
