package com.codequality.checker.dto;

import com.codequality.checker.model.Severity;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** One history row. A null score is unavailable. A numeric score with partial coverage is provisional and has no grade. */
public record HistorySummary(UUID id, Instant analyzedAt, String fileName, int totalDefects,
                             Map<Severity, Integer> severityCounts, Integer qualityScore,
                             String grade, long executionTimeMs, boolean partialCoverage) {

    public static HistorySummary of(AnalysisResponse report) {
        return new HistorySummary(report.id(), report.analyzedAt(), report.fileName(),
                report.totalDefects(), report.severityCounts(), report.qualityScore().score(),
                report.qualityScore().grade(), report.executionTimeMs(), report.qualityScore().partialCoverage());
    }
}
