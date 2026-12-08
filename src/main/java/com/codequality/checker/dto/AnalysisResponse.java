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
 * @param id                identifies the saved analysis in the history API
 * @param lineCount         number of lines in the submitted source
 * @param duplicatesRemoved findings dropped because another finding had the same line, category and name
 * @param engines           configured engines and whether they are implemented
 * @param engineRuns        what happened to each engine during this analysis
 */
public record AnalysisResponse(UUID id, Instant analyzedAt, String fileName, int lineCount,
                               int totalDefects,
                               Map<Severity, Integer> severityCounts,
                               Map<DefectType, Integer> categoryCounts,
                               List<Defect> defects, int duplicatesRemoved,
                               QualityScore qualityScore, long executionTimeMs,
                               List<EngineStatus> engines, List<EngineRun> engineRuns) {
}
