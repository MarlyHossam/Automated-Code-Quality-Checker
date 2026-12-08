package com.codequality.checker.analyzer.pmd;

/**
 * Signals a failed PMD run to its caller. When per-request engine reporting is
 * available, the integration layer can translate this exception into a failed
 * engine status while retaining findings from engines that completed.
 */
public class PmdAnalysisException extends RuntimeException {
    PmdAnalysisException(String message) {
        super(message);
    }

    PmdAnalysisException(String message, Throwable cause) {
        super(message, cause);
    }
}
