package com.codequality.checker.dto;

import java.time.Instant;
import java.util.UUID;

/** One entry in the analysis history list. */
public record AnalysisSummary(UUID id, String fileName, Instant analyzedAt, AnalysisStatus status,
                              Integer score, int totalDefects, int highCount, int mediumCount, int lowCount) {
}
