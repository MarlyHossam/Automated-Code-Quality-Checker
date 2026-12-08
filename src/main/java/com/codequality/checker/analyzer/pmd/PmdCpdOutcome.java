package com.codequality.checker.analyzer.pmd;

import com.codequality.checker.model.Defect;
import java.util.List;
import java.util.stream.Stream;
import net.sourceforge.pmd.lang.ast.ParseException;

/** Request-local findings and technical diagnostics from the independent PMD and CPD stages. */
record PmdCpdOutcome(Stage pmd, Stage cpd) {
    record Stage(List<Defect> findings, Throwable failure) {
        Stage {
            findings = List.copyOf(findings);
        }

        boolean completed() {
            return failure == null;
        }
    }

    List<Defect> findings() {
        return Stream.concat(pmd.findings().stream(), cpd.findings().stream()).toList();
    }

    boolean completed() {
        return pmd.completed() && cpd.completed();
    }

    boolean partial() {
        return !completed() && (pmd.completed() || cpd.completed()
                || !pmd.findings().isEmpty() || !cpd.findings().isEmpty());
    }

    boolean pmdParseFailed() {
        return pmd.failure() instanceof ParseException || pmd.failure() instanceof PmdAnalysisException exception
                && exception.getCause() instanceof ParseException;
    }

    String message() {
        if (completed()) {
            return null;
        }
        if (pmd.completed()) {
            if (!cpd.findings().isEmpty()) {
                return "Duplicate code checks could not be completed; PMD rule findings and available duplication results are included.";
            }
            return "Duplicate code checks could not be completed; PMD rule findings are included.";
        }
        if (cpd.completed()) {
            return pmdParseFailed()
                    ? "PMD rules were not applied because the source could not be parsed; duplication results are included."
                    : "PMD rules could not be completed; duplication results are included.";
        }
        return partial()
                ? "PMD rules and duplicate code checks could not be completed; available findings are included."
                : "PMD rules and duplicate code checks could not be completed.";
    }
}
