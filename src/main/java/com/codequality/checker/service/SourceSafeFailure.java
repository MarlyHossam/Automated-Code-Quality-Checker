package com.codequality.checker.service;

/**
 * A copy of an engine exception that keeps its type and stack trace, and its causes, but not its messages, so it
 * can be logged safely. Parsers and compilers often quote the submitted source in exception messages.
 */
final class SourceSafeFailure extends RuntimeException {
    private static final int MAX_CAUSES = 10;

    private SourceSafeFailure(Throwable original, Throwable cause) {
        super(original.getClass().getName() + " (message omitted: it can contain submitted source)", cause,
                false, true);
        setStackTrace(original.getStackTrace());
    }

    static SourceSafeFailure of(Throwable original) {
        return copy(original, 0);
    }

    private static SourceSafeFailure copy(Throwable original, int depth) {
        Throwable cause = original.getCause();
        boolean copyCause = cause != null && cause != original && depth < MAX_CAUSES;
        return new SourceSafeFailure(original, copyCause ? copy(cause, depth + 1) : null);
    }
}
