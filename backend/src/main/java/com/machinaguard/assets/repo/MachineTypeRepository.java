package com.machinaguard.assets.repo;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.machinaguard.assets.domain.MachineType;

public interface MachineTypeRepository extends JpaRepository<MachineType, UUID> {

    /**
     * The types this organization may use: the globally seeded ones plus its
     * own. A tenant must not see another tenant's custom types, and must always
     * see the global ones or it starts with nothing to choose from.
     */
    @Query("""
            select t from MachineType t
            where t.organization is null or t.organization.id = :organizationId
            order by t.name asc
            """)
    List<MachineType> findAvailable(@Param("organizationId") UUID organizationId);

    @Query("""
            select t from MachineType t
            where t.id = :typeId
              and (t.organization is null or t.organization.id = :organizationId)
            """)
    Optional<MachineType> findUsable(
            @Param("typeId") UUID typeId, @Param("organizationId") UUID organizationId);
}
