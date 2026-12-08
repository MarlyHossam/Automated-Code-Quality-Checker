package com.codequality.checker.dto;

/**
 * Execution metrics for one analysis.
 *
 * @param totalTimeMs        wall-clock time of the whole analysis, in milliseconds with microsecond precision
 * @param rawFindings        findings returned by all engines before deduplication
 * @param duplicatesRemoved  findings merged into another finding by deduplication
 * @param reportedFindings   findings in the final report
 */
public record AnalysisMetrics(double totalTimeMs, int rawFindings, int duplicatesRemoved, int reportedFindings,
                              int succeededEngines, int partialEngines, int failedEngines, int skippedEngines) {
}
