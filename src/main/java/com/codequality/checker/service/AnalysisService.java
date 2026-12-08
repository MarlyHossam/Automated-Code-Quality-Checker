package com.codequality.checker.service;

import com.codequality.checker.analyzer.CodeAnalyzer;
import com.codequality.checker.dto.AnalysisRequest;
import com.codequality.checker.dto.AnalysisResponse;
import com.codequality.checker.dto.EngineStatus;
import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.DetectionEngine;
import com.codequality.checker.model.Severity;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Service;

@Service
public class AnalysisService {
    private final Map<DetectionEngine, CodeAnalyzer> analyzers = new EnumMap<>(DetectionEngine.class);

    public AnalysisService(List<CodeAnalyzer> analyzers) {
        for (CodeAnalyzer analyzer : analyzers) {
            if (this.analyzers.putIfAbsent(analyzer.engine(), analyzer) != null) {
                throw new IllegalStateException("Duplicate analyzer for engine " + analyzer.engine());
            }
        }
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
        var defects = new ArrayList<Defect>();
        var statuses = engineStatuses();
        var categories = new EnumMap<DefectType, Integer>(DefectType.class);
        var severities = new EnumMap<Severity, Integer>(Severity.class);

        for (Severity severity : Severity.values()) {
            severities.put(severity, 0);
        }
        for (DefectType category : DefectType.values()) {
            categories.put(category, 0);
        }
        for (EngineStatus status : statuses) {
            if (status.implemented()) {
                CodeAnalyzer analyzer = analyzers.get(status.id());
                for (Defect defect : analyzer.analyze(request.fileName(), request.sourceCode())) {
                    defects.add(defect.withEngine(status.id()));
                    categories.merge(defect.category(), 1, Integer::sum);
                    severities.merge(defect.severity(), 1, Integer::sum);
                }
            }
        }
        defects.sort(Comparator.comparingInt(Defect::lineNumber)
                .thenComparing(Defect::columnNumber, Comparator.nullsLast(Comparator.naturalOrder())));
        long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        return new AnalysisResponse(request.fileName(), defects.size(), severities, categories,
                List.copyOf(defects), elapsed, statuses);
    }
}
