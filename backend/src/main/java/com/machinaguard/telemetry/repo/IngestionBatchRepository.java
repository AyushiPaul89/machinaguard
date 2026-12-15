package com.machinaguard.telemetry.repo;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.machinaguard.telemetry.domain.IngestionBatch;

public interface IngestionBatchRepository extends JpaRepository<IngestionBatch, UUID> {

    @Query("""
            select b from IngestionBatch b
            where b.id = :batchId and b.organization.id = :organizationId
            """)
    Optional<IngestionBatch> findScoped(
            @Param("batchId") UUID batchId, @Param("organizationId") UUID organizationId);

    @Query("""
            select b from IngestionBatch b
            where b.organization.id = :organizationId
            order by b.createdAt desc
            limit 50
            """)
    List<IngestionBatch> findRecent(@Param("organizationId") UUID organizationId);
}
