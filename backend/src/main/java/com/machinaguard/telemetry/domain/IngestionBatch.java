package com.machinaguard.telemetry.domain;

import java.time.Instant;
import java.util.UUID;

import com.machinaguard.assets.domain.Machine;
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
 * One upload or push of readings, kept whether it succeeded or not.
 *
 * <p>The row is the audit trail for data that later drives a maintenance
 * decision. When a technician disputes an alert -- "that machine was off on
 * Tuesday" -- this is what says where Tuesday's readings came from, who sent
 * them, and how many rows were rejected on the way in.
 *
 * <p>Rejected rows are counted, not discarded silently. A CSV where 400 of 500
 * rows failed to parse has a column-mapping problem, and the uploader needs to
 * be told rather than left believing the data landed.
 */
@Entity
@Table(name = "ingestion_batches")
public class IngestionBatch {

    @Id
    @GeneratedValue
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organization_id", nullable = false, updatable = false)
    private Organization organization;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "machine_id")
    private Machine machine;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, length = 20)
    private IngestionSource source;

    @Column(name = "filename", length = 255)
    private String filename;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private BatchStatus status = BatchStatus.PENDING;

    @Column(name = "total_rows", nullable = false)
    private int totalRows;

    @Column(name = "accepted_rows", nullable = false)
    private int acceptedRows;

    @Column(name = "rejected_rows", nullable = false)
    private int rejectedRows;

    @Column(name = "uploaded_by")
    private UUID uploadedBy;

    @Column(name = "created_at", nullable = false, updatable = false, insertable = false)
    private Instant createdAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    protected IngestionBatch() {}

    public IngestionBatch(
            Organization organization, Machine machine, IngestionSource source, UUID uploadedBy) {
        this.organization = organization;
        this.machine = machine;
        this.source = source;
        this.uploadedBy = uploadedBy;
    }

    /**
     * Records the outcome.
     *
     * <p>The schema's count constraint requires accepted + rejected to be no
     * more than total, so the three are set together rather than being left to
     * drift apart across separate setters.
     */
    public void complete(int total, int accepted, int rejected, Instant at) {
        this.totalRows = total;
        this.acceptedRows = accepted;
        this.rejectedRows = rejected;
        this.status = rejected > 0 && accepted == 0 ? BatchStatus.FAILED : BatchStatus.COMPLETED;
        this.completedAt = at;
    }

    public void fail(int total, Instant at) {
        this.totalRows = total;
        this.rejectedRows = total;
        this.status = BatchStatus.FAILED;
        this.completedAt = at;
    }

    public UUID getId() {
        return id;
    }

    public Machine getMachine() {
        return machine;
    }

    public IngestionSource getSource() {
        return source;
    }

    public String getFilename() {
        return filename;
    }

    public void setFilename(String filename) {
        this.filename = filename;
    }

    public BatchStatus getStatus() {
        return status;
    }

    public int getTotalRows() {
        return totalRows;
    }

    public int getAcceptedRows() {
        return acceptedRows;
    }

    public int getRejectedRows() {
        return rejectedRows;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }
}
