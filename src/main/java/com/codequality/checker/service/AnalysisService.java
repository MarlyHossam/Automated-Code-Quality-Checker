package com.codequality.checker.service;

import com.codequality.checker.analyzer.CodeAnalyzer;
import com.codequality.checker.dto.AnalysisMetrics;
import com.codequality.checker.dto.AnalysisRequest;
import com.codequality.checker.dto.AnalysisResponse;
import com.codequality.checker.dto.AnalysisStatus;
import com.codequality.checker.dto.EngineRunResult;
import com.codequality.checker.analyzer.EngineAnalysisStatus;
import com.codequality.checker.dto.EngineStatus;
import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.DetectionEngine;
import com.codequality.checker.model.Severity;
import com.codequality.checker.service.dedup.DefectDeduplicator;
import com.codequality.checker.service.dedup.LocationAndDescriptionKeyStrategy;
import com.codequality.checker.service.engine.EngineExecutor;
import com.codequality.checker.service.scoring.QualityScoreCalculator;
import com.codequality.checker.service.scoring.ScoringProperties;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Orchestrates one analysis: run every engine in isolation, deduplicate, aggregate, score and measure.
 *
 * <p>The service contains no detection logic. Engines are discovered through Spring as {@link CodeAnalyzer}
 * components, one per {@link DetectionEngine}, so each team member can develop an engine independently.
 */
@Service
public class AnalysisService {
    private static final Comparator<Defect> REPORT_ORDER = Comparator.comparingInt(Defect::lineNumber)
            .thenComparing(Defect::columnNumber, Comparator.nullsLast(Comparator.naturalOrder()));

    private final Map<DetectionEngine, CodeAnalyzer> analyzers = new EnumMap<>(DetectionEngine.class);
    private final EngineExecutor executor;
    private final DefectDeduplicator deduplicator;
    private final QualityScoreCalculator scoreCalculator;

    @Autowired
    public AnalysisService(List<CodeAnalyzer> analyzers, EngineExecutor executor,
                           DefectDeduplicator deduplicator, QualityScoreCalculator scoreCalculator) {
        for (CodeAnalyzer analyzer : analyzers) {
            if (this.analyzers.putIfAbsent(analyzer.engine(), analyzer) != null) {
                throw new IllegalStateException("Duplicate analyzer for engine " + analyzer.engine());
            }
        }
        this.executor = executor;
        this.deduplicator = deduplicator;
        this.scoreCalculator = scoreCalculator;
    }

    /** Convenience constructor with the default collaborators, for tests and non-Spring use. */
    public AnalysisService(List<CodeAnalyzer> analyzers) {
        this(analyzers, new EngineExecutor(),
                new DefectDeduplicator(new LocationAndDescriptionKeyStrategy(), true),
                new QualityScoreCalculator(ScoringProperties.defaults()));
    }

    public List<EngineStatus> engineStatuses() {
        var statuses = new ArrayList<EngineStatus>();
        for (DetectionEngine engine : DetectionEngine.values()) {
            statuses.add(new EngineStatus(engine, engine.displayName(), engine.owner(), engine.purpose(),
                    EngineExecutor.isImplemented(analyzers.get(engine))));
        }
        return List.copyOf(statuses);
    }

    public AnalysisResponse analyze(AnalysisRequest request) {
        long started = System.nanoTime();
        Instant analyzedAt = Instant.now();

        var engineResults = new ArrayList<EngineRunResult>();
        var rawFindings = new ArrayList<Defect>();
        for (DetectionEngine engine : DetectionEngine.values()) {
            var outcome = executor.execute(engine, analyzers.get(engine), request.fileName(), request.sourceCode());
            engineResults.add(outcome.result());
            rawFindings.addAll(outcome.defects());
        }

        var deduplicated = deduplicator.deduplicate(rawFindings);
        var defects = new ArrayList<>(deduplicated.defects());
        defects.sort(REPORT_ORDER);

        var severities = new EnumMap<Severity, Integer>(Severity.class);
        var categories = new EnumMap<DefectType, Integer>(DefectType.class);
        for (Severity severity : Severity.values()) severities.put(severity, 0);
        for (DefectType category : DefectType.values()) categories.put(category, 0);
        for (Defect defect : defects) {
            severities.merge(defect.severity(), 1, Integer::sum);
            categories.merge(defect.category(), 1, Integer::sum);
        }

        AnalysisStatus status = AnalysisStatus.of(engineResults);
        var quality = scoreCalculator.calculate(severities, status, engineResults);

        long elapsedNanos = System.nanoTime() - started;
        var metrics = new AnalysisMetrics(TimeUnit.NANOSECONDS.toMicros(elapsedNanos) / 1_000.0,
                rawFindings.size(), deduplicated.duplicatesRemoved(), defects.size(),
                count(engineResults, EngineAnalysisStatus.SUCCESS), count(engineResults, EngineAnalysisStatus.PARTIAL),
                count(engineResults, EngineAnalysisStatus.FAILED), count(engineResults, EngineAnalysisStatus.SKIPPED));

        return new AnalysisResponse(request.fileName(), defects.size(), severities, categories,
                List.copyOf(defects), TimeUnit.NANOSECONDS.toMillis(elapsedNanos), engineStatuses(),
                null, analyzedAt, status, List.copyOf(engineResults), metrics, quality);
    }

    private static int count(List<EngineRunResult> results, EngineAnalysisStatus status) {
        return (int) results.stream().filter(result -> result.status() == status).count();
    }
}
