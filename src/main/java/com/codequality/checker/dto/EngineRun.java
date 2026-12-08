package com.codequality.checker.dto;

import com.codequality.checker.model.DetectionEngine;

/**
 * Execution metrics for one engine in one analysis.
 *
 * @param defectsFound valid findings the engine returned, before deduplication
 * @param message      why the engine did not complete, or a note about dropped findings; null otherwise
 */
public record EngineRun(DetectionEngine id, String name, Status status, long durationMs,
                        int defectsFound, String message) {

    public enum Status {
        /** The engine finished and its findings are in the report. */
        COMPLETED,
        /** The engine reported useful findings but could not run all of its analysis; see the message. */
        PARTIAL,
        /** The engine threw an exception or returned an unusable result. */
        FAILED,
        /** The engine did not finish within the configured timeout. */
        TIMED_OUT,
        /** The engine is not implemented yet, so it was not run. */
        SKIPPED
    }
}
