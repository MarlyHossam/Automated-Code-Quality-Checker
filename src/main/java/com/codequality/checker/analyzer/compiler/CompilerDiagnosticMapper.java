package com.codequality.checker.analyzer.compiler;

import com.codequality.checker.model.Defect;
import com.codequality.checker.model.Severity;

import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;

import java.util.Locale;
import java.util.UUID;

final class CompilerDiagnosticMapper {

    private CompilerDiagnosticMapper() {
    }

    static Defect map(
            Diagnostic<? extends JavaFileObject> diagnostic,
            String fileName,
            boolean syntaxPhase) {

        String message =
                diagnostic.getMessage(Locale.ROOT);

        long line = diagnostic.getLineNumber();

        if (line < 1 || line > Integer.MAX_VALUE) {
            throw new IllegalStateException(
                    "Compiler diagnostic has no valid line number: "
                            + diagnostic.getCode()
            );
        }

        long column = diagnostic.getColumnNumber();

        Integer columnNumber =
                column >= 1 && column <= Integer.MAX_VALUE
                        ? (int) column
                        : null;

        var classification =
                CompilerDiagnosticRules.classify(
                        diagnostic.getCode(),
                        message,
                        syntaxPhase
                );

        return new Defect(
                UUID.randomUUID(),
                classification.name(),
                classification.category(),
                Severity.HIGH,
                fileName,
                (int) line,
                columnNumber,
                message,
                classification.suggestedSolution()
        );
    }
}
