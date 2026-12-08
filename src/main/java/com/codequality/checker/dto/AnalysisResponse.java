package com.codequality.checker.dto;

import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.Severity;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Unified analysis report.
 *
 * <p>The first seven components are the original API contract and keep their meaning. {@code engines} still
 * equals {@code GET /api/engines}; per-run engine outcomes are reported separately in {@code engineResults}.
 *
 * @param analysisId identifier in the analysis history, or {@code null} if the report could not be saved
 */
public record AnalysisResponse(String fileName, int totalDefects,
                               Map<Severity, Integer> severityCounts,
                               Map<DefectType, Integer> categoryCounts,
                               List<Defect> defects, long executionTimeMs,
                               List<EngineStatus> engines,
                               UUID analysisId, Instant analyzedAt, AnalysisStatus status,
                               List<EngineRunResult> engineResults, AnalysisMetrics metrics,
                               QualityScore quality) {

    public AnalysisResponse withAnalysisId(UUID id) {
        return new AnalysisResponse(fileName, totalDefects, severityCounts, categoryCounts, defects,
                executionTimeMs, engines, id, analyzedAt, status, engineResults, metrics, quality);
    }
}
