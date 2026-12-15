package com.machinaguard.assets.repo;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.machinaguard.assets.domain.Machine;

/**
 * Tenant-scoped machine access.
 *
 * <p>There is deliberately no {@code findById}. Every lookup takes an
 * organization id, so a cross-tenant read cannot be written by accident -- the
 * compiler stops it rather than a code review having to catch it. The
 * inherited {@code JpaRepository.findById} is shadowed by nothing, so the rule
 * is a convention enforced by not offering a convenient alternative; callers
 * reach for the scoped method because it is the one that exists here.
 */
public interface MachineRepository extends JpaRepository<Machine, UUID> {

    @Query("""
            select m from Machine m
            join fetch m.factory
            join fetch m.machineType
            where m.id = :machineId and m.organization.id = :organizationId
            """)
    Optional<Machine> findScoped(
            @Param("machineId") UUID machineId, @Param("organizationId") UUID organizationId);

    @Query(
            value = """
                    select m from Machine m
                    join fetch m.factory
                    join fetch m.machineType
                    where m.organization.id = :organizationId
                      and (:factoryId is null or m.factory.id = :factoryId)
                    """,
            countQuery = """
                    select count(m) from Machine m
                    where m.organization.id = :organizationId
                      and (:factoryId is null or m.factory.id = :factoryId)
                    """)
    Page<Machine> findPageScoped(
            @Param("organizationId") UUID organizationId,
            @Param("factoryId") UUID factoryId,
            Pageable pageable);

    boolean existsByOrganization_IdAndAssetCode(UUID organizationId, String assetCode);

    /** Used by the scheduled jobs, which run per organization. */
    @Query("""
            select m from Machine m
            where m.organization.id = :organizationId and m.status <> 'DECOMMISSIONED'
            """)
    List<Machine> findMonitored(@Param("organizationId") UUID organizationId);
}
