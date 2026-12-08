package com.codequality.checker.integration;

import com.codequality.checker.analyzer.CodeAnalyzer;
import com.codequality.checker.dto.AnalysisRequest;
import com.codequality.checker.dto.AnalysisResponse;
import com.codequality.checker.dto.AnalysisStatus;
import com.codequality.checker.dto.EngineRunResult;
import com.codequality.checker.analyzer.EngineAnalysisStatus;
import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.DetectionEngine;
import com.codequality.checker.model.Severity;
import com.codequality.checker.service.AnalysisService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static com.codequality.checker.integration.TestDefects.defect;
import static com.codequality.checker.model.DetectionEngine.CUSTOM_LOGIC;
import static com.codequality.checker.model.DetectionEngine.JAVA_COMPILER;
import static com.codequality.checker.model.DetectionEngine.PMD_CPD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Engine integration, failure isolation, attribution and execution metrics in {@link AnalysisService}. */
class EngineIntegrationTests {
    private static final AnalysisRequest REQUEST =
            new AnalysisRequest("Main.java", "class Main {\n  int x;\n  void run() {}\n}\n");

    @Test
    void runsAllThreeImplementedEnginesAndAttributesEveryFinding() {
        var compiler = engine(JAVA_COMPILER, defect("Missing semicolon", DefectType.SYNTAX, Severity.HIGH, 3, "Add ';'."));
        var logic = engine(CUSTOM_LOGIC, defect("Unused field", DefectType.VARIABLE_DATA, Severity.LOW, 2, "x is never read."));
        var pmd = engine(PMD_CPD, defect("Empty method", DefectType.MAINTAINABILITY, Severity.MEDIUM, 3, "run() is empty."));

        AnalysisResponse report = new AnalysisService(List.of(pmd, compiler, logic)).analyze(REQUEST);

        assertThat(report.status()).isEqualTo(AnalysisStatus.COMPLETE);
        assertThat(report.totalDefects()).isEqualTo(3);
        assertThat(report.engineResults()).extracting(EngineRunResult::engine)
                .containsExactly(JAVA_COMPILER, CUSTOM_LOGIC, PMD_CPD);
        assertThat(report.engineResults()).extracting(EngineRunResult::status).containsOnly(EngineAnalysisStatus.SUCCESS);
        assertThat(report.engineResults()).extracting(EngineRunResult::findings).containsExactly(1, 1, 1);
        assertThat(report.defects()).extracting(Defect::name, Defect::engine).containsExactly(
                org.assertj.core.groups.Tuple.tuple("Unused field", CUSTOM_LOGIC),
                org.assertj.core.groups.Tuple.tuple("Missing semicolon", JAVA_COMPILER),
                org.assertj.core.groups.Tuple.tuple("Empty method", PMD_CPD));
        assertThat(report.defects()).allSatisfy(d -> assertThat(d.detectedBy()).containsExactly(d.engine()));
        assertThat(report.quality().score()).isEqualTo(100 - 10 - 4 - 1);
        assertThat(report.metrics().succeededEngines()).isEqualTo(3);
        assertThat(report.metrics().failedEngines()).isZero();
        assertThat(report.metrics().skippedEngines()).isZero();
    }

    @Test
    void skipsUnimplementedEnginesWithoutCallingThem() {
        CodeAnalyzer pending = legacyEngineMock();
        when(pending.engine()).thenReturn(JAVA_COMPILER);
        when(pending.isImplemented()).thenReturn(false);
        var logic = engine(CUSTOM_LOGIC, defect("Unused field", DefectType.VARIABLE_DATA, Severity.LOW, 2, "Unused."));

        AnalysisResponse report = new AnalysisService(List.of(pending, logic)).analyze(REQUEST);

        verify(pending, never()).analyze(anyString(), anyString());
        assertThat(result(report, JAVA_COMPILER).status()).isEqualTo(EngineAnalysisStatus.SKIPPED);
        assertThat(result(report, JAVA_COMPILER).durationMs()).isZero();
        // No component registered at all for PMD_CPD: also skipped.
        assertThat(result(report, PMD_CPD).status()).isEqualTo(EngineAnalysisStatus.SKIPPED);
        assertThat(report.status()).isEqualTo(AnalysisStatus.PARTIAL);
        assertThat(report.metrics().skippedEngines()).isEqualTo(2);
        assertThat(report.quality().basis()).contains("1 of 3");
    }

    @Test
    void reportsNotAnalyzedAndNoScoreWhenNoEngineRuns() {
        AnalysisResponse report = new AnalysisService(List.of()).analyze(REQUEST);

        assertThat(report.status()).isEqualTo(AnalysisStatus.NOT_ANALYZED);
        assertThat(report.totalDefects()).isZero();
        assertThat(report.defects()).isEmpty();
        assertThat(report.quality().score()).isNull();
        assertThat(report.metrics().rawFindings()).isZero();
        assertThat(report.metrics().skippedEngines()).isEqualTo(3);
    }

    @Test
    void oneFailingEngineDoesNotStopTheOthersAndLeaksNoDetails() {
        CodeAnalyzer failing = legacyEngineMock();
        when(failing.engine()).thenReturn(CUSTOM_LOGIC);
        when(failing.isImplemented()).thenReturn(true);
        when(failing.analyze(anyString(), anyString()))
                .thenThrow(new IllegalStateException("secret C:/server/path password=123"));
        var compiler = engine(JAVA_COMPILER, defect("Missing semicolon", DefectType.SYNTAX, Severity.HIGH, 3, "Add ';'."));
        var pmd = engine(PMD_CPD, defect("Empty method", DefectType.MAINTAINABILITY, Severity.MEDIUM, 3, "Empty."));

        AnalysisResponse report = new AnalysisService(List.of(compiler, failing, pmd)).analyze(REQUEST);

        EngineRunResult failed = result(report, CUSTOM_LOGIC);
        assertThat(failed.status()).isEqualTo(EngineAnalysisStatus.FAILED);
        assertThat(failed.findings()).isZero();
        assertThat(failed.message()).doesNotContain("secret", "C:/", "password", "IllegalStateException");
        assertThat(report.defects()).extracting(Defect::engine).containsExactlyInAnyOrder(JAVA_COMPILER, PMD_CPD);
        assertThat(report.status()).isEqualTo(AnalysisStatus.PARTIAL);
        assertThat(report.metrics().failedEngines()).isEqualTo(1);
        assertThat(report.metrics().succeededEngines()).isEqualTo(2);
        assertThat(report.quality().score()).isNotNull();
        assertThat(report.quality().basis()).startsWith("Provisional").contains("2 of 3");
    }

    @Test
    void stackOverflowAndNullResultsAreIsolatedFailures() {
        CodeAnalyzer recursive = legacyEngineMock();
        when(recursive.engine()).thenReturn(JAVA_COMPILER);
        when(recursive.isImplemented()).thenReturn(true);
        when(recursive.analyze(anyString(), anyString())).thenThrow(new StackOverflowError());
        CodeAnalyzer returnsNull = legacyEngineMock();
        when(returnsNull.engine()).thenReturn(CUSTOM_LOGIC);
        when(returnsNull.isImplemented()).thenReturn(true);
        when(returnsNull.analyze(anyString(), anyString())).thenReturn(null);
        var pmd = engine(PMD_CPD, defect("Empty method", DefectType.MAINTAINABILITY, Severity.MEDIUM, 3, "Empty."));

        AnalysisResponse report = new AnalysisService(List.of(recursive, returnsNull, pmd)).analyze(REQUEST);

        assertThat(result(report, JAVA_COMPILER).status()).isEqualTo(EngineAnalysisStatus.FAILED);
        assertThat(result(report, CUSTOM_LOGIC).status()).isEqualTo(EngineAnalysisStatus.FAILED);
        assertThat(result(report, PMD_CPD).status()).isEqualTo(EngineAnalysisStatus.SUCCESS);
        assertThat(report.totalDefects()).isEqualTo(1);
    }

    @Test
    void allEnginesFailingIsNotReportedAsSuccess() {
        CodeAnalyzer failing = legacyEngineMock();
        when(failing.engine()).thenReturn(PMD_CPD);
        when(failing.isImplemented()).thenReturn(true);
        when(failing.analyze(anyString(), anyString())).thenThrow(new RuntimeException("boom"));

        AnalysisResponse report = new AnalysisService(List.of(failing)).analyze(REQUEST);

        assertThat(report.status()).isEqualTo(AnalysisStatus.NOT_ANALYZED);
        assertThat(report.quality().score()).isNull();
    }

    @Test
    void invalidFindingsAreDiscardedAndTheEngineIsMarkedPartial() {
        Defect valid = defect("Unused field", DefectType.VARIABLE_DATA, Severity.LOW, 2, "Unused.");
        Defect noCategory = new Defect(UUID.randomUUID(), "Bad", null, Severity.LOW, "Main.java", 1, null, "d", "s");
        Defect zeroLine = defect("Bad line", DefectType.LOGIC, Severity.LOW, 0, "Line zero.");
        var logic = engine(CUSTOM_LOGIC, valid, noCategory, zeroLine);

        AnalysisResponse report = new AnalysisService(List.of(logic)).analyze(REQUEST);

        EngineRunResult result = result(report, CUSTOM_LOGIC);
        assertThat(result.status()).isEqualTo(EngineAnalysisStatus.PARTIAL);
        assertThat(result.findings()).isEqualTo(1);
        assertThat(result.message()).isEqualTo("2 invalid findings were discarded.");
        assertThat(report.defects()).extracting(Defect::name).containsExactly("Unused field");
        assertThat(report.metrics().partialEngines()).isEqualTo(1);
    }

    @Test
    void serviceAttributionReplacesWhateverTheEngineSet() {
        Defect claimsOtherEngine = defect("Unused", DefectType.VARIABLE_DATA, Severity.LOW, 2, "Unused.")
                .withEngine(JAVA_COMPILER);
        Defect noIdNoSolution = new Defect(null, "No id", DefectType.LOGIC, Severity.LOW, null, 1, null, "d", null);

        AnalysisResponse report = new AnalysisService(List.of(engine(CUSTOM_LOGIC, claimsOtherEngine, noIdNoSolution)))
                .analyze(REQUEST);

        assertThat(report.defects()).extracting(Defect::engine).containsOnly(CUSTOM_LOGIC);
        Defect filled = report.defects().stream().filter(d -> d.name().equals("No id")).findFirst().orElseThrow();
        assertThat(filled.id()).isNotNull();
        assertThat(filled.fileName()).isEqualTo("Main.java");
        assertThat(filled.suggestedSolution()).isNotBlank();
    }

    @Test
    void mergesDuplicatesAcrossEnginesAndCountsThemInTheMetrics() {
        var compiler = engine(JAVA_COMPILER,
                defect("Unused variable", DefectType.VARIABLE_DATA, Severity.LOW, 2, "Variable 'x' is never used."));
        var pmd = engine(PMD_CPD,
                defect("UnusedPrivateField", DefectType.VARIABLE_DATA, Severity.MEDIUM, 2, "variable x is never used"),
                defect("Field naming", DefectType.MAINTAINABILITY, Severity.LOW, 2, "Use a descriptive name."));

        AnalysisResponse report = new AnalysisService(List.of(compiler, pmd)).analyze(REQUEST);

        assertThat(report.metrics().rawFindings()).isEqualTo(3);
        assertThat(report.metrics().duplicatesRemoved()).isEqualTo(1);
        assertThat(report.metrics().reportedFindings()).isEqualTo(2);
        assertThat(report.totalDefects()).isEqualTo(2);
        Defect merged = report.defects().stream().filter(d -> d.category() == DefectType.VARIABLE_DATA)
                .findFirst().orElseThrow();
        assertThat(merged.engine()).isEqualTo(JAVA_COMPILER);
        assertThat(merged.detectedBy()).containsExactly(JAVA_COMPILER, PMD_CPD);
        assertThat(merged.severity()).isEqualTo(Severity.MEDIUM);
        assertThat(report.severityCounts()).containsEntry(Severity.MEDIUM, 1).containsEntry(Severity.LOW, 1);
        // Per-engine counts are reported before deduplication.
        assertThat(result(report, PMD_CPD).findings()).isEqualTo(2);
    }

    @Test
    void measuresEngineAndTotalExecutionTime() {
        CodeAnalyzer slow = legacyEngineMock();
        when(slow.engine()).thenReturn(CUSTOM_LOGIC);
        when(slow.isImplemented()).thenReturn(true);
        doAnswer(invocation -> {
            Thread.sleep(30);
            return List.of();
        }).when(slow).analyze(anyString(), anyString());

        AnalysisResponse report = new AnalysisService(List.of(slow)).analyze(REQUEST);

        double engineMs = result(report, CUSTOM_LOGIC).durationMs();
        assertThat(engineMs).isGreaterThanOrEqualTo(30.0);
        assertThat(report.metrics().totalTimeMs()).isGreaterThanOrEqualTo(engineMs);
        assertThat((double) report.executionTimeMs()).isCloseTo(report.metrics().totalTimeMs(), within(1.0));
    }

    @Test
    void anEngineThatCannotReportItsStatusIsTreatedAsPending() {
        CodeAnalyzer broken = legacyEngineMock();
        when(broken.engine()).thenReturn(PMD_CPD);
        when(broken.isImplemented()).thenThrow(new IllegalStateException("misconfigured"));

        var service = new AnalysisService(List.of(broken));
        AnalysisResponse report = service.analyze(REQUEST);

        assertThat(result(report, PMD_CPD).status()).isEqualTo(EngineAnalysisStatus.SKIPPED);
        assertThat(service.engineStatuses()).allSatisfy(status -> assertThat(status.implemented()).isFalse());
        verify(broken, never()).analyze(anyString(), anyString());
    }

    private static CodeAnalyzer engine(DetectionEngine engine, Defect... findings) {
        CodeAnalyzer analyzer = legacyEngineMock();
        when(analyzer.engine()).thenReturn(engine);
        when(analyzer.isImplemented()).thenReturn(true);
        when(analyzer.analyze(anyString(), anyString())).thenReturn(List.of(findings));
        return analyzer;
    }

    /**
     * A mock of an engine that implements only the original {@code analyze} method. Mockito does not run
     * interface default methods by default, so let {@code analyzeWithStatus} use the real adapter.
     */
    static CodeAnalyzer legacyEngineMock() {
        CodeAnalyzer analyzer = mock(CodeAnalyzer.class);
        when(analyzer.analyzeWithStatus(anyString(), anyString())).thenCallRealMethod();
        return analyzer;
    }

    private static EngineRunResult result(AnalysisResponse report, DetectionEngine engine) {
        return report.engineResults().stream().filter(r -> r.engine() == engine).findFirst().orElseThrow();
    }
}
