package com.machinaguard.assets.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import com.machinaguard.common.audit.Auditable;
import com.machinaguard.tenancy.domain.Factory;
import com.machinaguard.tenancy.domain.Organization;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * A physical machine being monitored.
 *
 * <p>{@code organizationId} is carried directly even though it is reachable
 * through {@code factory.organization}. Every tenant-scoped query filters on
 * it, and going through the factory would either force a join on the hottest
 * path in the application or risk a lazy load inside a loop.
 *
 * <p>{@code hourlyOutputValue} is what makes downtime quantifiable. Without it
 * the product can say a machine is at risk; with it the product can say what
 * the risk is worth, which is the difference between an alert a plant manager
 * reads and one they act on.
 */
@Entity
@Table(name = "machines")
public class Machine extends Auditable {

    @Id
    @GeneratedValue
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organization_id", nullable = false, updatable = false)
    private Organization organization;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "factory_id", nullable = false)
    private Factory factory;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "machine_type_id", nullable = false)
    private MachineType machineType;

    @Column(name = "asset_code", nullable = false, length = 40)
    private String assetCode;

    @Column(name = "name", nullable = false, length = 120)
    private String name;

    @Column(name = "manufacturer", length = 80)
    private String manufacturer;

    @Column(name = "model", length = 80)
    private String model;

    @Column(name = "serial_number", length = 80)
    private String serialNumber;

    @Column(name = "installed_at")
    private LocalDate installedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "criticality", nullable = false, length = 20)
    private Criticality criticality = Criticality.MEDIUM;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private MachineStatus status = MachineStatus.RUNNING;

    @Column(name = "hourly_output_value", precision = 12, scale = 2)
    private BigDecimal hourlyOutputValue;

    @Column(name = "location_note", length = 120)
    private String locationNote;

    protected Machine() {}

    public Machine(
            Organization organization,
            Factory factory,
            MachineType machineType,
            String assetCode,
            String name) {
        this.organization = organization;
        this.factory = factory;
        this.machineType = machineType;
        this.assetCode = normaliseAssetCode(assetCode);
        this.name = name;
    }

    /**
     * Upper-cased and trimmed.
     *
     * <p>Asset codes get typed by hand and read off labels, so "cnc-001" and
     * "CNC-001" are the same machine to everyone except the unique constraint.
     * Normalising on the way in stops a factory ending up with both.
     */
    public static String normaliseAssetCode(String code) {
        return code == null ? null : code.trim().toUpperCase(java.util.Locale.ROOT);
    }

    public boolean isMonitored() {
        return status != MachineStatus.DECOMMISSIONED;
    }

    public UUID getId() {
        return id;
    }

    public Organization getOrganization() {
        return organization;
    }

    public Factory getFactory() {
        return factory;
    }

    public MachineType getMachineType() {
        return machineType;
    }

    public String getAssetCode() {
        return assetCode;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getManufacturer() {
        return manufacturer;
    }

    public void setManufacturer(String manufacturer) {
        this.manufacturer = manufacturer;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
    }

    public String getSerialNumber() {
        return serialNumber;
    }

    public void setSerialNumber(String serialNumber) {
        this.serialNumber = serialNumber;
    }

    public LocalDate getInstalledAt() {
        return installedAt;
    }

    public void setInstalledAt(LocalDate installedAt) {
        this.installedAt = installedAt;
    }

    public Criticality getCriticality() {
        return criticality;
    }

    public void setCriticality(Criticality criticality) {
        this.criticality = criticality;
    }

    public MachineStatus getStatus() {
        return status;
    }

    public void setStatus(MachineStatus status) {
        this.status = status;
    }

    public BigDecimal getHourlyOutputValue() {
        return hourlyOutputValue;
    }

    public void setHourlyOutputValue(BigDecimal hourlyOutputValue) {
        this.hourlyOutputValue = hourlyOutputValue;
    }

    public String getLocationNote() {
        return locationNote;
    }

    public void setLocationNote(String locationNote) {
        this.locationNote = locationNote;
    }

    public void setFactory(Factory factory) {
        this.factory = factory;
    }
}
