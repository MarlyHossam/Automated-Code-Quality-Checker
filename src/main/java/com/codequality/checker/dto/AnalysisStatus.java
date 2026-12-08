package com.codequality.checker.dto;

import com.codequality.checker.analyzer.EngineAnalysisStatus;
import java.util.Collection;

/** Coverage of a whole analysis, derived from the engine outcomes. */
public enum AnalysisStatus {
    /** Every engine ran and returned only valid findings. */
    COMPLETE,
    /** At least one engine produced findings, but another failed, was skipped or returned invalid findings. */
    PARTIAL,
    /** No engine produced findings, so the defect status of the source is undetermined. */
    NOT_ANALYZED;

    public static AnalysisStatus of(Collection<EngineRunResult> results) {
        long contributing = results.stream().filter(EngineRunResult::contributed).count();
        if (contributing == 0) {
            return NOT_ANALYZED;
        }
        boolean allClean = results.stream().allMatch(result -> result.status() == EngineAnalysisStatus.SUCCESS);
        return allClean ? COMPLETE : PARTIAL;
    }
}
