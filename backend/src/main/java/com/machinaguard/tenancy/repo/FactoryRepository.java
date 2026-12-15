package com.machinaguard.tenancy.repo;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.machinaguard.tenancy.domain.Factory;

public interface FactoryRepository extends JpaRepository<Factory, UUID> {

    /**
     * Every lookup is scoped by organization, including by primary key.
     *
     * <p>There is no {@code findById} in this interface on purpose. A plain
     * {@code findById} would return another tenant's factory, and the caller
     * would have to remember to check -- which is exactly the kind of check
     * that gets forgotten. Requiring the organization id in the signature
     * makes the safe call the only available one.
     */
    Optional<Factory> findByIdAndOrganization_Id(UUID id, UUID organizationId);

    List<Factory> findAllByOrganization_IdOrderByNameAsc(UUID organizationId);

    boolean existsByOrganization_IdAndCode(UUID organizationId, String code);
}
