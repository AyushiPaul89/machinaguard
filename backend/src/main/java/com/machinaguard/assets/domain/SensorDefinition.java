package com.machinaguard.assets.domain;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * What a sensor code means: its unit and the range a healthy machine of any
 * kind sits in.
 *
 * <p>Global, not per-tenant. VIBRATION_RMS in mm/s means the same thing in
 * every factory, and letting each customer redefine it would make cross-tenant
 * model training impossible later.
 */
@Entity
@Table(name = "sensor_definitions")
public class SensorDefinition {

    @Id
    @GeneratedValue
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @Column(name = "code", nullable = false, length = 40)
    private String code;

    @Column(name = "display_name", nullable = false, length = 80)
    private String displayName;

    @Column(name = "unit", nullable = false, length = 20)
    private String unit;

    @Column(name = "value_type", nullable = false, length = 20)
    private String valueType;

    @Column(name = "typical_min")
    private Double typicalMin;

    @Column(name = "typical_max")
    private Double typicalMax;

    protected SensorDefinition() {}

    public UUID getId() {
        return id;
    }

    public String getCode() {
        return code;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getUnit() {
        return unit;
    }

    public String getValueType() {
        return valueType;
    }

    public Double getTypicalMin() {
        return typicalMin;
    }

    public Double getTypicalMax() {
        return typicalMax;
    }
}
