package com.codequality.checker.analyzer.compiler;

import com.codequality.checker.model.Defect;
import com.codequality.checker.model.Severity;

import java.util.UUID;

final class CompilerDiagnosticMapper {

    private CompilerDiagnosticMapper() {
    }

    static Defect map(
            String fileName,
            CompilerDiagnosticLocationResolver.Location location,
            CompilerDiagnosticRules.Classification classification,
            String message) {

        return new Defect(
                UUID.randomUUID(),
                classification.name(),
                classification.category(),
                Severity.HIGH,
                fileName,
                location.line(),
                location.column(),
                message,
                classification.suggestedSolution()
        );
    }
}
