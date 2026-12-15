package com.machinaguard.assets.repo;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.machinaguard.assets.domain.SensorDefinition;

public interface SensorDefinitionRepository extends JpaRepository<SensorDefinition, UUID> {

    Optional<SensorDefinition> findByCode(String code);

    boolean existsByCode(String code);
}
