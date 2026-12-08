package com.codequality.checker.integration;

import com.codequality.checker.dto.AnalysisComparison;
import com.codequality.checker.dto.AnalysisResponse;
import com.codequality.checker.dto.AnalysisSummary;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.Severity;
import com.codequality.checker.service.history.AnalysisComparisonService;
import com.codequality.checker.service.history.AnalysisHistoryService;
import com.codequality.checker.service.history.AnalysisNotFoundException;
import com.codequality.checker.dto.StoredAnalysis;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static com.codequality.checker.integration.TestDefects.defect;
import static com.codequality.checker.integration.TestReports.fixedEngine;
import static com.codequality.checker.integration.TestReports.report;
import static com.codequality.checker.model.DetectionEngine.CUSTOM_LOGIC;
import static com.codequality.checker.model.DetectionEngine.JAVA_COMPILER;
import static com.codequality.checker.model.DetectionEngine.PMD_CPD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AnalysisComparisonTests {
    private final AnalysisHistoryService history = mock(AnalysisHistoryService.class);
    private final AnalysisComparisonService comparisons = new AnalysisComparisonService(history);

    @Test
    void reportsScoreAndCountChangesAndMatchesFindingsThatMovedLines() {
        AnalysisResponse before = complete("Main.java",
                defect("Unused variable", DefectType.VARIABLE_DATA, Severity.LOW, 3, "x is never read."),
                defect("Division by zero", DefectType.LOGIC, Severity.HIGH, 8, "Divisor can be zero."));
        AnalysisResponse after = complete("Main.java",
                defect("Unused variable", DefectType.VARIABLE_DATA, Severity.LOW, 5, "x is never read."),
                defect("Long method", DefectType.MAINTAINABILITY, Severity.MEDIUM, 2, "run() is too long."));
        UUID baseId = stub(before);
        UUID targetId = stub(after);

        AnalysisComparison comparison = comparisons.compare(baseId, targetId);

        assertThat(comparison.base().id()).isEqualTo(baseId);
        assertThat(comparison.target().id()).isEqualTo(targetId);
        assertThat(comparison.scoreChange()).isEqualTo((100 - 4 - 1) - (100 - 10 - 1));
        assertThat(comparison.totalDefectChange()).isZero();
        assertThat(comparison.severityChanges()).containsEntry(Severity.HIGH, -1).containsEntry(Severity.MEDIUM, 1)
                .containsEntry(Severity.LOW, 0);
        assertThat(comparison.categoryChanges()).containsEntry(DefectType.LOGIC, -1)
                .containsEntry(DefectType.MAINTAINABILITY, 1).containsEntry(DefectType.VARIABLE_DATA, 0);
        assertThat(comparison.unchangedDefects()).isEqualTo(1);
        assertThat(comparison.newDefects()).extracting(d -> d.name()).containsExactly("Long method");
        assertThat(comparison.resolvedDefects()).extracting(d -> d.name()).containsExactly("Division by zero");
        assertThat(comparison.notes()).isEmpty();
    }

    @Test
    void explainsWhenTheScoreCannotBeComparedOrFilesDiffer() {
        UUID baseId = stub(report("Main.java"));
        UUID targetId = stub(complete("Other.java"));

        AnalysisComparison comparison = comparisons.compare(baseId, targetId);

        assertThat(comparison.scoreChange()).isNull();
        assertThat(comparison.notes()).hasSize(3);
        assertThat(String.join(" ", comparison.notes())).contains("different files", "not scored", "coverage");
    }

    @Test
    void failsClearlyWhenAnAnalysisIsMissing() {
        UUID existing = stub(complete("Main.java"));
        UUID missing = UUID.randomUUID();
        when(history.get(missing)).thenThrow(new AnalysisNotFoundException(missing));

        assertThatThrownBy(() -> comparisons.compare(existing, missing)).isInstanceOf(AnalysisNotFoundException.class);
    }

    private static AnalysisResponse complete(String file, com.codequality.checker.model.Defect... defects) {
        return report(file, fixedEngine(JAVA_COMPILER), fixedEngine(CUSTOM_LOGIC, defects), fixedEngine(PMD_CPD));
    }

    private UUID stub(AnalysisResponse report) {
        UUID id = UUID.randomUUID();
        AnalysisResponse saved = report.withAnalysisId(id);
        when(history.get(id)).thenReturn(new StoredAnalysis(saved, "class Main {}"));
        when(history.summary(id)).thenReturn(new AnalysisSummary(id, saved.fileName(), saved.analyzedAt(),
                saved.status(), saved.quality().score(), saved.totalDefects(), 0, 0, 0));
        return id;
    }
}
