package com.codequality.checker.analyzer;

/** Outcome of one detection engine for one analysis request. */
public enum EngineAnalysisStatus {
    /** The engine completed its analysis. Zero findings is still a success. */
    SUCCESS,
    /** The engine produced useful findings but could not complete its whole analysis. */
    PARTIAL,
    /** The engine could not produce a reliable result. It carries no findings. */
    FAILED,
    /** The engine was intentionally not run, for example because it is not implemented or available. */
    SKIPPED
}
