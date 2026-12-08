package com.codequality.checker.service.engine;

import com.codequality.checker.analyzer.CodeAnalyzer;
import com.codequality.checker.analyzer.EngineAnalysisResult;
import com.codequality.checker.analyzer.EngineAnalysisStatus;
import com.codequality.checker.dto.EngineRunResult;
import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DetectionEngine;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Runs one detection engine in isolation and turns its {@link EngineAnalysisResult} into an
 * {@link EngineRunResult} for the API.
 *
 * <p>An exception, an invalid result or a pending implementation in one engine never prevents the other engines
 * from running. Technical details are logged on the server; the API only receives user-safe messages. Everything
 * here is local to the call, so concurrent requests cannot see each other's status.
 */
@Component
public class EngineExecutor {
    static final String PENDING_MESSAGE = "Pending implementation. The engine was not run.";
    static final String MISSING_MESSAGE = "No analyzer component is registered for this engine.";
    static final String EXCEPTION_MESSAGE = "The engine failed during analysis. Technical details were logged on the server.";
    static final String NULL_RESULT_MESSAGE = "The engine returned no result. Technical details were logged on the server.";
    static final String DEFAULT_FAILED_MESSAGE = "The engine could not analyze this source.";
    static final String DEFAULT_PARTIAL_MESSAGE = "The engine could not complete its analysis. Results may be incomplete.";
    static final String DEFAULT_SKIPPED_MESSAGE = "The engine did not run for this analysis.";
    static final String DEFAULT_SOLUTION = "No suggested solution was provided.";
    static final int MAX_MESSAGE_LENGTH = 300;

    private static final Logger log = LoggerFactory.getLogger(EngineExecutor.class);

    /** Result of one engine run: the execution record and the valid, attributed findings. */
    public record Outcome(EngineRunResult result, List<Defect> defects) {
    }

    public Outcome execute(DetectionEngine engine, CodeAnalyzer analyzer, String fileName, String sourceCode) {
        if (analyzer == null) {
            return new Outcome(result(engine, EngineAnalysisStatus.SKIPPED, 0, 0, MISSING_MESSAGE), List.of());
        }
        if (!isImplemented(analyzer)) {
            return new Outcome(result(engine, EngineAnalysisStatus.SKIPPED, 0, 0, PENDING_MESSAGE), List.of());
        }

        long started = System.nanoTime();
        EngineAnalysisResult reported;
        try {
            reported = analyzer.analyzeWithStatus(fileName, sourceCode);
        } catch (Exception | StackOverflowError | LinkageError failure) {
            // OutOfMemoryError and other VM errors are deliberately not caught.
            double elapsed = elapsedMs(started);
            log.error("Engine {} failed while analyzing {}", engine, fileName, failure);
            return new Outcome(result(engine, EngineAnalysisStatus.FAILED, elapsed, 0, EXCEPTION_MESSAGE), List.of());
        }
        if (reported == null) {
            double elapsed = elapsedMs(started);
            log.error("Engine {} returned a null result while analyzing {}", engine, fileName);
            return new Outcome(result(engine, EngineAnalysisStatus.FAILED, elapsed, 0, NULL_RESULT_MESSAGE), List.of());
        }

        // FAILED and SKIPPED results carry no findings (enforced by EngineAnalysisResult).
        if (reported.status() == EngineAnalysisStatus.FAILED || reported.status() == EngineAnalysisStatus.SKIPPED) {
            double elapsed = elapsedMs(started);
            String fallback = reported.status() == EngineAnalysisStatus.FAILED ? DEFAULT_FAILED_MESSAGE : DEFAULT_SKIPPED_MESSAGE;
            log.info("Engine {} reported {} for {}", engine, reported.status(), fileName);
            return new Outcome(result(engine, reported.status(), elapsed, 0,
                    safeMessage(reported.message(), fallback)), List.of());
        }

        var valid = new ArrayList<Defect>(reported.defects().size());
        int discarded = 0;
        for (Defect defect : reported.defects()) {
            String problem = contractViolation(defect);
            if (problem == null) {
                valid.add(normalize(defect, engine, fileName));
            } else {
                discarded++;
                log.warn("Engine {} returned an invalid finding for {}: {}", engine, fileName, problem);
            }
        }
        double elapsed = elapsedMs(started);

        boolean partial = reported.status() == EngineAnalysisStatus.PARTIAL || discarded > 0;
        var message = new StringBuilder();
        if (reported.status() == EngineAnalysisStatus.PARTIAL) {
            message.append(safeMessage(reported.message(), DEFAULT_PARTIAL_MESSAGE));
        } else if (reported.message() != null && !reported.message().isBlank()) {
            message.append(safeMessage(reported.message(), ""));
        }
        if (discarded > 0) {
            if (!message.isEmpty()) message.append(' ');
            message.append(discarded).append(" invalid ").append(discarded == 1 ? "finding was" : "findings were")
                    .append(" discarded.");
        }
        if (message.isEmpty()) {
            message.append(valid.size()).append(valid.size() == 1 ? " finding." : " findings.");
        }
        return new Outcome(result(engine, partial ? EngineAnalysisStatus.PARTIAL : EngineAnalysisStatus.SUCCESS,
                elapsed, valid.size(), message.toString()), List.copyOf(valid));
    }

    /** Reads an engine's implementation flag without letting a faulty override break the analysis. */
    public static boolean isImplemented(CodeAnalyzer analyzer) {
        try {
            return analyzer != null && analyzer.isImplemented();
        } catch (RuntimeException failure) {
            log.error("Engine {} could not report its implementation status", analyzer.getClass().getName(), failure);
            return false;
        }
    }

    /**
     * Engine messages are meant to be user-facing already. As a safeguard, remove control characters, collapse
     * whitespace and cap the length, so a careless message cannot flood or break the report.
     */
    static String safeMessage(String message, String fallback) {
        if (message == null) return fallback;
        String cleaned = message.replaceAll("\\p{Cntrl}", " ").replaceAll("\\s+", " ").trim();
        if (cleaned.isEmpty()) return fallback;
        return cleaned.length() <= MAX_MESSAGE_LENGTH ? cleaned : cleaned.substring(0, MAX_MESSAGE_LENGTH - 3) + "...";
    }

    /** Returns null when the defect meets the shared contract, otherwise a description of the problem. */
    private static String contractViolation(Defect defect) {
        if (defect == null) return "null finding";
        if (defect.category() == null) return "missing category";
        if (defect.severity() == null) return "missing severity";
        if (isBlank(defect.name())) return "missing name";
        if (isBlank(defect.description())) return "missing description";
        if (defect.lineNumber() < 1) return "line " + defect.lineNumber() + " is not one-based";
        if (defect.columnNumber() != null && defect.columnNumber() < 1) {
            return "column " + defect.columnNumber() + " is not one-based";
        }
        return null;
    }

    /** Fills optional fields and attributes the finding to the engine that actually produced it. */
    private static Defect normalize(Defect defect, DetectionEngine engine, String fileName) {
        return new Defect(
                defect.id() != null ? defect.id() : UUID.randomUUID(),
                defect.name(), defect.category(), defect.severity(),
                isBlank(defect.fileName()) ? fileName : defect.fileName(),
                defect.lineNumber(), defect.columnNumber(), defect.description(),
                isBlank(defect.suggestedSolution()) ? DEFAULT_SOLUTION : defect.suggestedSolution(),
                engine, null);
    }

    private static EngineRunResult result(DetectionEngine engine, EngineAnalysisStatus status, double durationMs,
                                          int findings, String message) {
        return new EngineRunResult(engine, engine.displayName(), status, durationMs, findings, message);
    }

    static double elapsedMs(long startedNanos) {
        long micros = (System.nanoTime() - startedNanos) / 1_000;
        return micros / 1_000.0;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
