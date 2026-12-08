package com.codequality.checker.persistence;

import com.codequality.checker.dto.AnalysisStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * One saved analysis. Summary columns support listing without reading the large text columns; the full report
 * is stored as JSON so the response model can evolve without database migrations.
 */
@Entity
@Table(name = "analysis_record", indexes = @Index(name = "idx_analysis_analyzed_at", columnList = "analyzedAt"))
public class AnalysisRecord {
    @Id
    private UUID id;

    @Column(nullable = false, length = 255)
    private String fileName;

    @Column(nullable = false)
    private Instant analyzedAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AnalysisStatus status;

    private Integer score;
    private int totalDefects;
    private int highCount;
    private int mediumCount;
    private int lowCount;

    @Lob
    @Column(nullable = false)
    private String sourceCode;

    @Lob
    @Column(nullable = false)
    private String reportJson;

    protected AnalysisRecord() {
        // Required by JPA.
    }

    public AnalysisRecord(UUID id, String fileName, Instant analyzedAt, AnalysisStatus status, Integer score,
                          int totalDefects, int highCount, int mediumCount, int lowCount,
                          String sourceCode, String reportJson) {
        this.id = id;
        this.fileName = fileName;
        this.analyzedAt = analyzedAt;
        this.status = status;
        this.score = score;
        this.totalDefects = totalDefects;
        this.highCount = highCount;
        this.mediumCount = mediumCount;
        this.lowCount = lowCount;
        this.sourceCode = sourceCode;
        this.reportJson = reportJson;
    }

    public UUID getId() { return id; }
    public String getFileName() { return fileName; }
    public Instant getAnalyzedAt() { return analyzedAt; }
    public AnalysisStatus getStatus() { return status; }
    public Integer getScore() { return score; }
    public int getTotalDefects() { return totalDefects; }
    public int getHighCount() { return highCount; }
    public int getMediumCount() { return mediumCount; }
    public int getLowCount() { return lowCount; }
    public String getSourceCode() { return sourceCode; }
    public String getReportJson() { return reportJson; }
}
