package com.codequality.checker;

import com.codequality.checker.analyzer.CodeAnalyzer;
import com.codequality.checker.dto.AnalysisRequest;
import com.codequality.checker.dto.AnalysisResponse;
import com.codequality.checker.dto.EngineRun;
import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.DetectionEngine;
import com.codequality.checker.model.Severity;
import com.codequality.checker.service.AnalysisHistoryService;
import com.codequality.checker.service.AnalysisNotFoundException;
import com.codequality.checker.service.AnalysisService;
import com.codequality.checker.service.QualityScorer;
import com.codequality.checker.service.ReportPdfService;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AnalysisFeatureTests {
    private static final AnalysisRequest REQUEST = new AnalysisRequest("Main.java", "class Main {\n}\n");

    @Test
    void keepsResultsFromHealthyEnginesWhenAnotherEngineThrows() {
        var service = new AnalysisService(List.of(
                engine(DetectionEngine.JAVA_COMPILER, (file, source) -> {
                    throw new IllegalStateException("compiler exploded");
                }),
                engine(DetectionEngine.CUSTOM_LOGIC, (file, source) -> List.of(
                        defect("Division by zero", DefectType.LOGIC, Severity.HIGH, 3)))));

        AnalysisResponse report = service.analyze(REQUEST);

        assertThat(report.totalDefects()).isEqualTo(1);
        assertThat(run(report, DetectionEngine.JAVA_COMPILER).status()).isEqualTo(EngineRun.Status.FAILED);
        assertThat(run(report, DetectionEngine.JAVA_COMPILER).message())
                .contains("IllegalStateException", "compiler exploded");
        assertThat(run(report, DetectionEngine.CUSTOM_LOGIC).status()).isEqualTo(EngineRun.Status.COMPLETED);
        assertThat(run(report, DetectionEngine.PMD_CPD).status()).isEqualTo(EngineRun.Status.SKIPPED);
        assertThat(report.qualityScore().partialCoverage()).isTrue();
    }

    @Test
    void reportsATimeoutInsteadOfWaitingForASlowEngine() {
        var service = new AnalysisService(List.of(
                engine(DetectionEngine.PMD_CPD, (file, source) -> {
                    try {
                        Thread.sleep(5_000);
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                    }
                    return List.of();
                }),
                engine(DetectionEngine.CUSTOM_LOGIC, (file, source) -> List.of())), Duration.ofMillis(200));

        long started = System.nanoTime();
        AnalysisResponse report = service.analyze(REQUEST);

        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(3));
        assertThat(run(report, DetectionEngine.PMD_CPD).status()).isEqualTo(EngineRun.Status.TIMED_OUT);
        assertThat(run(report, DetectionEngine.CUSTOM_LOGIC).status()).isEqualTo(EngineRun.Status.COMPLETED);
    }

    @Test
    void treatsANullResultAsAFailureAndDropsInvalidFindings() {
        var service = new AnalysisService(List.of(
                engine(DetectionEngine.JAVA_COMPILER, (file, source) -> null),
                engine(DetectionEngine.CUSTOM_LOGIC, (file, source) -> Arrays.asList(
                        null,
                        defect("No line", DefectType.LOGIC, Severity.LOW, 0),
                        new Defect(UUID.randomUUID(), "No severity", DefectType.LOGIC, null, file, 2, null, "", ""),
                        defect("Valid", DefectType.LOGIC, Severity.LOW, 2)))));

        AnalysisResponse report = service.analyze(REQUEST);

        assertThat(run(report, DetectionEngine.JAVA_COMPILER).status()).isEqualTo(EngineRun.Status.FAILED);
        EngineRun logic = run(report, DetectionEngine.CUSTOM_LOGIC);
        assertThat(logic.status()).isEqualTo(EngineRun.Status.COMPLETED);
        assertThat(logic.defectsFound()).isEqualTo(1);
        assertThat(logic.message()).contains("Ignored 3 invalid findings");
        assertThat(report.defects()).extracting(Defect::name).containsExactly("Valid");
    }

    @Test
    void removesDuplicatesAcrossEnginesAndKeepsTheMostSevere() {
        var service = new AnalysisService(List.of(
                engine(DetectionEngine.JAVA_COMPILER, (file, source) -> List.of(
                        defect("Division by zero", DefectType.LOGIC, Severity.MEDIUM, 4),
                        defect("Missing semicolon", DefectType.SYNTAX, Severity.HIGH, 7))),
                engine(DetectionEngine.CUSTOM_LOGIC, (file, source) -> List.of(
                        defect("  division BY   zero ", DefectType.LOGIC, Severity.HIGH, 4),
                        defect("Division by zero", DefectType.LOGIC, Severity.HIGH, 9),
                        defect("Division by zero", DefectType.MAINTAINABILITY, Severity.LOW, 4)))));

        AnalysisResponse report = service.analyze(REQUEST);

        assertThat(report.duplicatesRemoved()).isEqualTo(1);
        assertThat(report.totalDefects()).isEqualTo(4);
        Defect kept = report.defects().stream()
                .filter(defect -> defect.lineNumber() == 4 && defect.category() == DefectType.LOGIC).findFirst().orElseThrow();
        assertThat(kept.severity()).isEqualTo(Severity.HIGH);
        assertThat(kept.engine()).isEqualTo(DetectionEngine.CUSTOM_LOGIC);
        assertThat(report.severityCounts()).containsEntry(Severity.HIGH, 3).containsEntry(Severity.MEDIUM, 0)
                .containsEntry(Severity.LOW, 1);
        assertThat(run(report, DetectionEngine.CUSTOM_LOGIC).defectsFound()).isEqualTo(3);
    }

    @Test
    void recordsMetricsForEveryEngine() {
        var service = new AnalysisService(List.of(
                engine(DetectionEngine.CUSTOM_LOGIC, (file, source) -> List.of(
                        defect("A", DefectType.LOGIC, Severity.LOW, 1), defect("B", DefectType.LOGIC, Severity.LOW, 2)))));

        AnalysisResponse report = service.analyze(REQUEST);

        assertThat(report.engineRuns()).extracting(EngineRun::id)
                .containsExactly(DetectionEngine.JAVA_COMPILER, DetectionEngine.CUSTOM_LOGIC, DetectionEngine.PMD_CPD);
        assertThat(report.engineRuns()).allSatisfy(run -> assertThat(run.durationMs()).isNotNegative());
        assertThat(run(report, DetectionEngine.CUSTOM_LOGIC).defectsFound()).isEqualTo(2);
        assertThat(report.lineCount()).isEqualTo(2);
        assertThat(report.id()).isNotNull();
        assertThat(report.analyzedAt()).isNotNull();
    }

    @Test
    void scoresBySeverityWeightAndGrades() {
        var score = QualityScorer.score(Map.of(Severity.HIGH, 1, Severity.MEDIUM, 1, Severity.LOW, 2), true, false);
        assertThat(score.penalty()).isEqualTo(19);
        assertThat(score.score()).isEqualTo(81);
        assertThat(score.grade()).isEqualTo("B");

        assertThat(QualityScorer.score(Map.of(Severity.HIGH, 20), true, false).score()).isZero();
        assertThat(QualityScorer.score(Map.of(), true, false).grade()).isEqualTo("A");
        assertThat(QualityScorer.score(Map.of(Severity.HIGH, 4), true, false).grade()).isEqualTo("D");
        assertThat(QualityScorer.score(Map.of(Severity.HIGH, 5), true, false).grade()).isEqualTo("F");

        var undetermined = QualityScorer.score(Map.of(), false, true);
        assertThat(undetermined.score()).isNull();
        assertThat(undetermined.grade()).isNull();
    }

    @Test
    void leavesTheScoreUndeterminedWhenNoEngineCompletes() {
        var service = new AnalysisService(List.of(engine(DetectionEngine.CUSTOM_LOGIC, (file, source) -> {
            throw new RuntimeException("boom");
        })));
        assertThat(service.analyze(REQUEST).qualityScore().score()).isNull();
    }

    @Test
    void comparesTwoSavedAnalysesIgnoringMovedLines() {
        var findings = new ArrayList<List<Defect>>();
        findings.add(List.of(
                defect("Division by zero", DefectType.LOGIC, Severity.HIGH, 5),
                defect("Constant condition", DefectType.LOGIC, Severity.LOW, 8)));
        findings.add(List.of(
                defect("Division by zero", DefectType.LOGIC, Severity.HIGH, 6),
                defect("Potential array index out of bounds", DefectType.LOGIC, Severity.MEDIUM, 10)));
        var service = new AnalysisService(List.of(
                engine(DetectionEngine.CUSTOM_LOGIC, (file, source) -> findings.removeFirst())));
        var history = new AnalysisHistoryService(10);
        AnalysisResponse before = service.analyze(REQUEST);
        AnalysisResponse after = service.analyze(REQUEST);
        history.save(before, REQUEST.sourceCode());
        history.save(after, REQUEST.sourceCode());

        var comparison = history.compare(before.id(), after.id());

        assertThat(comparison.unchangedDefects()).isEqualTo(1);
        assertThat(comparison.newDefects()).extracting(Defect::name).containsExactly("Potential array index out of bounds");
        assertThat(comparison.resolvedDefects()).extracting(Defect::name).containsExactly("Constant condition");
        assertThat(comparison.scoreChange()).isEqualTo(after.qualityScore().score() - before.qualityScore().score());
        assertThat(comparison.severityChanges()).containsEntry(Severity.MEDIUM, 1).containsEntry(Severity.LOW, -1)
                .containsEntry(Severity.HIGH, 0);
        assertThat(comparison.totalDefectsChange()).isZero();
    }

    @Test
    void keepsOnlyTheNewestAnalysesUpToCapacity() {
        var service = new AnalysisService(List.of());
        var history = new AnalysisHistoryService(2);
        AnalysisResponse first = service.analyze(REQUEST);
        AnalysisResponse second = service.analyze(REQUEST);
        AnalysisResponse third = service.analyze(REQUEST);
        history.save(first, "a");
        history.save(second, "b");
        history.save(third, "c");

        assertThat(history.list()).extracting(summary -> summary.id()).containsExactly(third.id(), second.id());
        assertThat(history.find(second.id()).sourceCode()).isEqualTo("b");
        assertThatThrownBy(() -> history.find(first.id())).isInstanceOf(AnalysisNotFoundException.class);
        history.clear();
        assertThat(history.list()).isEmpty();
    }

    @Test
    void rendersAPdfReport() {
        var service = new AnalysisService(List.of(engine(DetectionEngine.CUSTOM_LOGIC, (file, source) -> List.of(
                defect("Division by zero", DefectType.LOGIC, Severity.HIGH, 3),
                defect("Constant condition", DefectType.LOGIC, Severity.LOW, 5)))));

        byte[] pdf = new ReportPdfService().render(service.analyze(REQUEST));

        assertThat(new String(pdf, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
        assertThat(pdf.length).isGreaterThan(1_000);
        assertThat(new ReportPdfService().render(new AnalysisService(List.of()).analyze(REQUEST))).isNotEmpty();
    }

    private static EngineRun run(AnalysisResponse report, DetectionEngine engine) {
        return report.engineRuns().stream().filter(run -> run.id() == engine).findFirst().orElseThrow();
    }

    private static Defect defect(String name, DefectType category, Severity severity, int line) {
        return new Defect(UUID.randomUUID(), name, category, severity, "Main.java", line, null,
                name + " description", "Fix " + name);
    }

    private static CodeAnalyzer engine(DetectionEngine id, BiFunction<String, String, List<Defect>> analysis) {
        return new CodeAnalyzer() {
            @Override
            public DetectionEngine engine() {
                return id;
            }

            @Override
            public boolean isImplemented() {
                return true;
            }

            @Override
            public List<Defect> analyze(String fileName, String sourceCode) {
                return analysis.apply(fileName, sourceCode);
            }
        };
    }
}
