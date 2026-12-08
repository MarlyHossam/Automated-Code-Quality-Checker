package com.codequality.checker.analyzer;

import com.codequality.checker.model.Defect;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * What one engine reports for one analysis request: its findings, its status and an optional message.
 *
 * <p>Create results with the factory methods. {@code FAILED} and {@code SKIPPED} results never carry findings:
 * a result with useful findings that could not complete is {@code PARTIAL}.
 *
 * <p>The {@code message} is shown to users. Use fixed, user-facing text such as "PMD rules were not applied
 * because the source could not be parsed." Never put exception messages, stack traces, paths or other internal
 * details in it; log those instead.
 *
 * <p>The analysis service validates every finding, discards invalid ones and adds engine attribution, so
 * engines create defects without setting {@code engine}.
 */
public record EngineAnalysisResult(List<Defect> defects, EngineAnalysisStatus status, String message) {

    public EngineAnalysisResult {
        Objects.requireNonNull(defects, "defects must not be null; use an empty list");
        Objects.requireNonNull(status, "status must not be null");
        if ((status == EngineAnalysisStatus.FAILED || status == EngineAnalysisStatus.SKIPPED) && !defects.isEmpty()) {
            throw new IllegalArgumentException(status + " results cannot carry findings; use PARTIAL instead");
        }
        // Defensive, unmodifiable copy. Null elements are kept so the service can discard them as invalid
        // findings instead of failing the whole engine.
        defects = Collections.unmodifiableList(new ArrayList<>(defects));
    }

    /** The analysis completed. {@code defects} may be empty. */
    public static EngineAnalysisResult success(List<Defect> defects) {
        return new EngineAnalysisResult(defects, EngineAnalysisStatus.SUCCESS, null);
    }

    /** Useful findings were produced, but part of the analysis could not run. */
    public static EngineAnalysisResult partial(List<Defect> defects, String message) {
        return new EngineAnalysisResult(defects, EngineAnalysisStatus.PARTIAL, message);
    }

    /** No reliable result could be produced. */
    public static EngineAnalysisResult failed(String message) {
        return new EngineAnalysisResult(List.of(), EngineAnalysisStatus.FAILED, message);
    }

    /** The engine intentionally did not run for this request. */
    public static EngineAnalysisResult skipped(String message) {
        return new EngineAnalysisResult(List.of(), EngineAnalysisStatus.SKIPPED, message);
    }
}
