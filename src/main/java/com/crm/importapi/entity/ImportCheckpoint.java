
package com.crm.importapi.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(
        name = "import_checkpoint",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_checkpoint_job",
                        columnNames = "job_id"
                )
        }
)
public class ImportCheckpoint {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "job_id", nullable = false, unique = true)
    private ImportJob job;

    @Column(name = "last_committed_record_number", nullable = false)
    private Long lastCommittedRecordNumber = 0L;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    protected void updateTimestamp() {
        updatedAt = LocalDateTime.now();
    }

    public ImportCheckpoint() {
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

    public Long getLastCommittedRecordNumber() {
        return lastCommittedRecordNumber;
    }

    public void setLastCommittedRecordNumber(Long recordNumber) {
        this.lastCommittedRecordNumber = recordNumber;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }
}
