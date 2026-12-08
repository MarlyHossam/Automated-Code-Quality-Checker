package com.codequality.checker.analyzer;

import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DetectionEngine;
import java.util.List;

/**
 * A detection engine. Spring registers one component per {@link DetectionEngine}; components are singletons
 * shared by concurrent requests, so keep all analysis state local to the method call.
 *
 * <p>Override exactly one of the two analysis methods:
 * <ul>
 *   <li>{@link #analyzeWithStatus} (preferred) to report SUCCESS, PARTIAL, FAILED or SKIPPED yourself;</li>
 *   <li>{@link #analyze} (original contract) when the engine either completes or throws. Returning normally,
 *       including with an empty list, is reported as SUCCESS.</li>
 * </ul>
 * Analyze source as data only: never compile it to runnable classes or execute it. Use one-based locations.
 * The service catches exceptions per engine and supplies engine attribution.
 */
public interface CodeAnalyzer {
    DetectionEngine engine();

    default boolean isImplemented() {
        return false;
    }

    /** Original contract: return the findings. Completing normally means the analysis succeeded. */
    default List<Defect> analyze(String fileName, String sourceCode) {
        throw new UnsupportedOperationException(engine() + " must override analyze or analyzeWithStatus");
    }

    /**
     * Analyze and report this engine's status for this request. The default adapts {@link #analyze}: its result
     * is a SUCCESS, and an exception is handled by the service as a FAILED engine.
     */
    default EngineAnalysisResult analyzeWithStatus(String fileName, String sourceCode) {
        List<Defect> defects = analyze(fileName, sourceCode);
        if (defects == null) {
            throw new IllegalStateException(engine() + " returned null from analyze; return an empty list instead");
        }
        return EngineAnalysisResult.success(defects);
    }
}
