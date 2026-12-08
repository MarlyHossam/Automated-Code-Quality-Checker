package com.codequality.checker.service;

import com.codequality.checker.analyzer.CodeAnalyzer;
import com.codequality.checker.dto.AnalysisRequest;
import com.codequality.checker.dto.AnalysisResponse;
import com.codequality.checker.dto.EngineRun;
import com.codequality.checker.dto.EngineStatus;
import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.DetectionEngine;
import com.codequality.checker.model.Severity;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Runs the implemented engines in parallel, isolates their failures, removes duplicate findings,
 * records execution metrics for each engine and scores the result.
 */
@Service
public class AnalysisService implements DisposableBean {
    public static final Duration DEFAULT_ENGINE_TIMEOUT = Duration.ofSeconds(10);
    private static final Logger log = LoggerFactory.getLogger(AnalysisService.class);
    private static final int MAX_MESSAGE_LENGTH = 300;
    private static final Comparator<Defect> REPORT_ORDER = Comparator.comparingInt(Defect::lineNumber)
            .thenComparing(Defect::columnNumber, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(Defect::severity);

    private final Map<DetectionEngine, CodeAnalyzer> analyzers = new EnumMap<>(DetectionEngine.class);
    private final Duration engineTimeout;
    private final ExecutorService executor;

    public AnalysisService(List<CodeAnalyzer> analyzers) {
        this(analyzers, DEFAULT_ENGINE_TIMEOUT);
    }

    @Autowired
    public AnalysisService(List<CodeAnalyzer> analyzers,
                           @Value("${checker.engine-timeout:10s}") Duration engineTimeout) {
        if (engineTimeout.isNegative() || engineTimeout.isZero()) {
            throw new IllegalArgumentException("checker.engine-timeout must be positive");
        }
        for (CodeAnalyzer analyzer : analyzers) {
            if (this.analyzers.putIfAbsent(analyzer.engine(), analyzer) != null) {
                throw new IllegalStateException("Duplicate analyzer for engine " + analyzer.engine());
            }
        }
        this.engineTimeout = engineTimeout;
        var threadNumber = new AtomicInteger();
        // Daemon threads so that an engine stuck past its timeout never blocks shutdown.
        this.executor = Executors.newFixedThreadPool(8, task -> {
            Thread thread = new Thread(task, "analysis-engine-" + threadNumber.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
    }

    public List<EngineStatus> engineStatuses() {
        var statuses = new ArrayList<EngineStatus>();
        for (DetectionEngine engine : DetectionEngine.values()) {
            CodeAnalyzer analyzer = analyzers.get(engine);
            statuses.add(new EngineStatus(engine, engine.displayName(), engine.owner(), engine.purpose(),
                    analyzer != null && analyzer.isImplemented()));
        }
        return List.copyOf(statuses);
    }

    public AnalysisResponse analyze(AnalysisRequest request) {
        long started = System.nanoTime();
        Instant analyzedAt = Instant.now();
        List<EngineStatus> statuses = engineStatuses();
        var runs = new EnumMap<DetectionEngine, EngineRun>(DetectionEngine.class);
        var tasks = new LinkedHashMap<DetectionEngine, Future<EngineOutcome>>();

        for (EngineStatus status : statuses) {
            if (status.implemented()) {
                CodeAnalyzer analyzer = analyzers.get(status.id());
                tasks.put(status.id(), executor.submit(() -> runEngine(analyzer, request)));
            } else {
                runs.put(status.id(), new EngineRun(status.id(), status.name(), EngineRun.Status.SKIPPED, 0, 0,
                        "Not implemented yet."));
            }
        }

        long deadline = started + engineTimeout.toNanos();
        var collected = new ArrayList<Defect>();
        for (var task : tasks.entrySet()) {
            DetectionEngine engine = task.getKey();
            Future<EngineOutcome> future = task.getValue();
            try {
                EngineOutcome outcome = future.get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
                collected.addAll(outcome.defects());
                runs.put(engine, outcome.toRun(engine));
            } catch (TimeoutException exception) {
                future.cancel(true);
                log.warn("Engine {} exceeded the {} timeout for {}", engine, engineTimeout, request.fileName());
                runs.put(engine, new EngineRun(engine, engine.displayName(), EngineRun.Status.TIMED_OUT,
                        engineTimeout.toMillis(), 0, "Stopped after " + engineTimeout.toMillis() + " ms."));
            } catch (ExecutionException exception) {
                log.error("Engine {} failed for {}", engine, request.fileName(), exception.getCause());
                runs.put(engine, new EngineRun(engine, engine.displayName(), EngineRun.Status.FAILED,
                        elapsedMillis(started), 0, describe(exception.getCause())));
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                future.cancel(true);
                runs.put(engine, new EngineRun(engine, engine.displayName(), EngineRun.Status.FAILED,
                        elapsedMillis(started), 0, "The analysis was interrupted."));
            }
        }

        List<Defect> unique = new ArrayList<>(DefectDeduplicator.deduplicate(collected));
        unique.sort(REPORT_ORDER);

        var severities = new EnumMap<Severity, Integer>(Severity.class);
        var categories = new EnumMap<DefectType, Integer>(DefectType.class);
        for (Severity severity : Severity.values()) {
            severities.put(severity, 0);
        }
        for (DefectType category : DefectType.values()) {
            categories.put(category, 0);
        }
        for (Defect defect : unique) {
            severities.merge(defect.severity(), 1, Integer::sum);
            categories.merge(defect.category(), 1, Integer::sum);
        }

        List<EngineRun> engineRuns = List.copyOf(runs.values());
        boolean anyCompleted = engineRuns.stream().anyMatch(run -> run.status() == EngineRun.Status.COMPLETED);
        boolean partial = engineRuns.stream().anyMatch(run -> run.status() != EngineRun.Status.COMPLETED);

        return new AnalysisResponse(UUID.randomUUID(), analyzedAt, request.fileName(),
                (int) request.sourceCode().lines().count(), unique.size(), severities, categories,
                List.copyOf(unique), collected.size() - unique.size(),
                QualityScorer.score(severities, anyCompleted, partial), elapsedMillis(started),
                statuses, engineRuns);
    }

    /** Runs on a worker thread. Converts engine exceptions into a failed outcome so they never reach the caller. */
    private EngineOutcome runEngine(CodeAnalyzer analyzer, AnalysisRequest request) {
        long started = System.nanoTime();
        DetectionEngine engine = analyzer.engine();
        try {
            List<Defect> result = analyzer.analyze(request.fileName(), request.sourceCode());
            if (result == null) {
                return EngineOutcome.failed(elapsedMillis(started), "The engine returned no result list.");
            }
            var valid = new ArrayList<Defect>();
            int dropped = 0;
            for (Defect defect : result) {
                if (defect == null || defect.category() == null || defect.severity() == null
                        || defect.lineNumber() < 1) {
                    dropped++;
                } else {
                    valid.add(defect.withEngine(engine));
                }
            }
            if (dropped > 0) {
                log.warn("Engine {} returned {} invalid findings for {}", engine, dropped, request.fileName());
            }
            String note = dropped == 0 ? null : "Ignored " + dropped + " invalid finding" + (dropped == 1 ? "" : "s")
                    + " (missing category or severity, or a line number below 1).";
            return new EngineOutcome(EngineRun.Status.COMPLETED, elapsedMillis(started), List.copyOf(valid), note);
        } catch (Exception | LinkageError | StackOverflowError exception) {
            log.error("Engine {} failed for {}", engine, request.fileName(), exception);
            return EngineOutcome.failed(elapsedMillis(started), describe(exception));
        }
    }

    private static String describe(Throwable failure) {
        String text = failure.getClass().getSimpleName()
                + (failure.getMessage() == null ? "" : ": " + failure.getMessage());
        text = "Engine error: " + text;
        return text.length() <= MAX_MESSAGE_LENGTH ? text : text.substring(0, MAX_MESSAGE_LENGTH - 1) + "…";
    }

    private static long elapsedMillis(long startedNanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos);
    }

    @Override
    public void destroy() {
        executor.shutdownNow();
    }

    private record EngineOutcome(EngineRun.Status status, long durationMs, List<Defect> defects, String message) {
        static EngineOutcome failed(long durationMs, String message) {
            return new EngineOutcome(EngineRun.Status.FAILED, durationMs, List.of(), message);
        }

        EngineRun toRun(DetectionEngine engine) {
            return new EngineRun(engine, engine.displayName(), status, durationMs, defects.size(), message);
        }
    }
}
