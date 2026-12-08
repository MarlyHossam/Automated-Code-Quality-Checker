package com.codequality.checker.model;

import java.util.List;
import java.util.UUID;

/**
 * One finding in the submitted source.
 *
 * <p>Engines create defects with the nine-argument constructor (no attribution). The analysis service then
 * adds {@code engine}, the engine that reported the finding first, and {@code detectedBy}, every engine that
 * reported the same underlying issue after deduplication.
 */
public record Defect(UUID id, String name, DefectType category, Severity severity,
                     String fileName, int lineNumber, Integer columnNumber,
                     String description, String suggestedSolution, DetectionEngine engine,
                     List<DetectionEngine> detectedBy) {

    public Defect {
        detectedBy = detectedBy != null ? List.copyOf(detectedBy)
                : engine != null ? List.of(engine) : List.of();
    }

    /** Constructor for engines: the service supplies engine attribution. */
    public Defect(UUID id, String name, DefectType category, Severity severity,
                  String fileName, int lineNumber, Integer columnNumber,
                  String description, String suggestedSolution) {
        this(id, name, category, severity, fileName, lineNumber, columnNumber,
                description, suggestedSolution, null, null);
    }

    /** Constructor kept for compatibility: a single reporting engine. */
    public Defect(UUID id, String name, DefectType category, Severity severity,
                  String fileName, int lineNumber, Integer columnNumber,
                  String description, String suggestedSolution, DetectionEngine engine) {
        this(id, name, category, severity, fileName, lineNumber, columnNumber,
                description, suggestedSolution, engine, null);
    }

    public Defect withEngine(DetectionEngine engine) {
        return new Defect(id, name, category, severity, fileName, lineNumber,
                columnNumber, description, suggestedSolution, engine, null);
    }
}
