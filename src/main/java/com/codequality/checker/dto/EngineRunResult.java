package com.codequality.checker.dto;

import com.codequality.checker.analyzer.EngineAnalysisStatus;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.codequality.checker.model.DetectionEngine;

/**
 * Execution record for one engine.
 *
 * @param durationMs time spent in the engine, in milliseconds with microsecond precision
 * @param findings   findings the engine returned before deduplication (valid findings only)
 * @param message    user-safe explanation; never contains exception details
 */
public record EngineRunResult(DetectionEngine engine, String name, EngineAnalysisStatus status,
                              double durationMs, int findings, String message) {

    /** True when the engine's findings are part of the report. */
    @JsonIgnore
    public boolean contributed() {
        return status == EngineAnalysisStatus.SUCCESS || status == EngineAnalysisStatus.PARTIAL;
    }
}
