
package com.crm.importapi.entity;

import com.crm.importapi.enums.ImportRowStatus;
import jakarta.persistence.*;

import java.time.LocalDateTime;

@Entity
@Table(
        name = "import_row",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_import_job_record",
                        columnNames = {"job_id", "record_number"}
                )
        },
        indexes = {
                @Index(
                        name = "idx_import_row_external_ref",
                        columnList = "job_id,external_ref"
                )
        }
)
public class ImportRow {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "job_id", nullable = false)
    private ImportJob job;

    @Column(name = "record_number", nullable = false)
    private Long recordNumber;

    @Column(name = "external_ref", length = 100)
    private String externalRef;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private ImportRowStatus status;

    @Column(name = "processed_at", nullable = false)
    private LocalDateTime processedAt;

    @PrePersist
    protected void onCreate() {
        processedAt = LocalDateTime.now();
    }

    public ImportRow() {
    }

    public Long getId() {
        return id;
    }

    public ImportJob getJob() {
        return job;
    }

    public void setJob(ImportJob job) {
        this.job = job;
    }

    public Long getRecordNumber() {
        return recordNumber;
    }

    public void setRecordNumber(Long recordNumber) {
        this.recordNumber = recordNumber;
    }

    public String getExternalRef() {
        return externalRef;
    }

    public void setExternalRef(String externalRef) {
        this.externalRef = externalRef;
    }

    public ImportRowStatus getStatus() {
        return status;
    }

    public void setStatus(ImportRowStatus status) {
        this.status = status;
    }

    public LocalDateTime getProcessedAt() {
        return processedAt;
    }
}
