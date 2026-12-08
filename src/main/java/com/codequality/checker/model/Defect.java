package com.codequality.checker.model;

import java.util.UUID;

public record Defect(UUID id, String name, DefectType category, Severity severity,
                     String fileName, int lineNumber, Integer columnNumber,
                     String description, String suggestedSolution, DetectionEngine engine) {

    public Defect(UUID id, String name, DefectType category, Severity severity,
                  String fileName, int lineNumber, Integer columnNumber,
                  String description, String suggestedSolution) {
        this(id, name, category, severity, fileName, lineNumber, columnNumber,
                description, suggestedSolution, null);
    }

    public Defect withEngine(DetectionEngine engine) {
        return new Defect(id, name, category, severity, fileName, lineNumber,
                columnNumber, description, suggestedSolution, engine);
    }
}
