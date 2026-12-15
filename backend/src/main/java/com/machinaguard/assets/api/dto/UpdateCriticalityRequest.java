package com.machinaguard.assets.api.dto;

import com.machinaguard.assets.domain.Criticality;

import jakarta.validation.constraints.NotNull;

/**
 * Criticality on its own endpoint.
 *
 * <p>Criticality is a business judgement about how much a machine matters to
 * output, which is the Plant Manager's call. Thresholds and machine details are
 * an engineering judgement, which is Maintenance's. Splitting the endpoint lets
 * the two roles be authorised separately instead of granting a Plant Manager
 * edit rights over everything just so they can mark a machine critical.
 */
public record UpdateCriticalityRequest(@NotNull Criticality criticality) {}
