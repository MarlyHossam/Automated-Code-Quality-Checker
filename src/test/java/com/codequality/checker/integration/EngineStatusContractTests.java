package com.codequality.checker.integration;

import com.codequality.checker.analyzer.CodeAnalyzer;
import com.codequality.checker.analyzer.EngineAnalysisResult;
import com.codequality.checker.analyzer.EngineAnalysisStatus;
import com.codequality.checker.analyzer.compiler.JavaCompilerAnalyzer;
import com.codequality.checker.analyzer.logic.CustomLogicAnalyzer;
import com.codequality.checker.analyzer.pmd.PmdCpdAnalyzer;
import com.codequality.checker.dto.AnalysisRequest;
import com.codequality.checker.dto.AnalysisResponse;
import com.codequality.checker.dto.AnalysisStatus;
import com.codequality.checker.dto.EngineRunResult;
import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.DetectionEngine;
import com.codequality.checker.model.Severity;
import com.codequality.checker.service.AnalysisService;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

import static com.codequality.checker.integration.TestDefects.defect;
import static com.codequality.checker.model.DetectionEngine.CUSTOM_LOGIC;
import static com.codequality.checker.model.DetectionEngine.JAVA_COMPILER;
import static com.codequality.checker.model.DetectionEngine.PMD_CPD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The shared {@link EngineAnalysisResult} contract and how the service turns it into engine statuses. */
class EngineStatusContractTests {
    private static final String SOURCE = "class Main {\n  int x;\n}\n";
    private static final Defect FINDING =
            defect("Unused field", DefectType.VARIABLE_DATA, Severity.LOW, 2, "x is never read.");

    // ---- The result object -------------------------------------------------------------------------

    @Test
    void factoriesSetStatusAndOptionalMessage() {
        assertThat(EngineAnalysisResult.success(List.of(FINDING)))
                .returns(EngineAnalysisStatus.SUCCESS, EngineAnalysisResult::status)
                .returns(null, EngineAnalysisResult::message);
        assertThat(EngineAnalysisResult.success(List.of()).defects()).isEmpty();
        assertThat(EngineAnalysisResult.partial(List.of(FINDING), "Only CPD ran."))
                .returns(EngineAnalysisStatus.PARTIAL, EngineAnalysisResult::status)
                .returns("Only CPD ran.", EngineAnalysisResult::message);
        assertThat(EngineAnalysisResult.failed(null))
                .returns(EngineAnalysisStatus.FAILED, EngineAnalysisResult::status)
                .returns(List.of(), EngineAnalysisResult::defects);
        assertThat(EngineAnalysisResult.skipped("Not available.").status()).isEqualTo(EngineAnalysisStatus.SKIPPED);
    }

    @Test
    void failedAndSkippedResultsCannotCarryFindings() {
        assertThatThrownBy(() -> new EngineAnalysisResult(List.of(FINDING), EngineAnalysisStatus.FAILED, null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("PARTIAL");
        assertThatThrownBy(() -> new EngineAnalysisResult(List.of(FINDING), EngineAnalysisStatus.SKIPPED, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new EngineAnalysisResult(null, EngineAnalysisStatus.SUCCESS, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new EngineAnalysisResult(List.of(), null, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void findingsAreCopiedAndUnmodifiable() {
        var source = new ArrayList<Defect>(List.of(FINDING));
        var result = EngineAnalysisResult.success(source);
        source.clear();

        assertThat(result.defects()).containsExactly(FINDING);
        assertThatThrownBy(() -> result.defects().add(FINDING)).isInstanceOf(UnsupportedOperationException.class);
    }

    // ---- Statuses reported by engines --------------------------------------------------------------

    @Test
    void successWithFindingsIsAttributedAndScored() {
        AnalysisResponse report = analyze(engine(PMD_CPD, source -> EngineAnalysisResult.success(List.of(FINDING))));

        EngineRunResult pmd = result(report, PMD_CPD);
        assertThat(pmd.status()).isEqualTo(EngineAnalysisStatus.SUCCESS);
        assertThat(pmd.findings()).isEqualTo(1);
        assertThat(report.defects()).singleElement().satisfies(defect -> {
            assertThat(defect.engine()).isEqualTo(PMD_CPD);
            assertThat(defect.detectedBy()).containsExactly(PMD_CPD);
        });
    }

    @Test
    void successWithZeroFindingsIsCoverageButFailureIsNot() {
        AnalysisResponse clean = analyze(
                engine(JAVA_COMPILER, source -> EngineAnalysisResult.success(List.of())),
                engine(CUSTOM_LOGIC, source -> EngineAnalysisResult.success(List.of())),
                engine(PMD_CPD, source -> EngineAnalysisResult.success(List.of())));
        AnalysisResponse broken = analyze(
                engine(JAVA_COMPILER, source -> EngineAnalysisResult.failed("Could not parse.")),
                engine(CUSTOM_LOGIC, source -> EngineAnalysisResult.failed("Could not parse.")),
                engine(PMD_CPD, source -> EngineAnalysisResult.failed("Could not parse.")));

        // Both reports have zero defects, but only one is a clean analysis.
        assertThat(clean.totalDefects()).isZero();
        assertThat(broken.totalDefects()).isZero();
        assertThat(clean.status()).isEqualTo(AnalysisStatus.COMPLETE);
        assertThat(clean.quality().score()).isEqualTo(100);
        assertThat(broken.status()).isEqualTo(AnalysisStatus.NOT_ANALYZED);
        assertThat(broken.quality().score()).isNull();
    }

    @Test
    void partialResultsKeepTheirFindingsAndMakeTheAnalysisPartial() {
        AnalysisResponse report = analyze(
                engine(JAVA_COMPILER, source -> EngineAnalysisResult.success(List.of())),
                engine(CUSTOM_LOGIC, source -> EngineAnalysisResult.success(List.of())),
                engine(PMD_CPD, source -> EngineAnalysisResult.partial(List.of(FINDING),
                        "PMD rules were not applied because the source could not be parsed; "
                                + "duplication results are included.")));

        EngineRunResult pmd = result(report, PMD_CPD);
        assertThat(pmd.status()).isEqualTo(EngineAnalysisStatus.PARTIAL);
        assertThat(pmd.findings()).isEqualTo(1);
        assertThat(pmd.message()).startsWith("PMD rules were not applied");
        assertThat(report.totalDefects()).isEqualTo(1);
        assertThat(report.status()).isEqualTo(AnalysisStatus.PARTIAL);
        assertThat(report.quality().basis()).startsWith("Provisional");
        assertThat(report.metrics().partialEngines()).isEqualTo(1);
    }

    @Test
    void partialWithoutMessageGetsADefaultAndDiscardedFindingsAreAppended() {
        Defect invalid = defect("No line", DefectType.LOGIC, Severity.LOW, 0, "Line zero.");
        AnalysisResponse report = analyze(engine(PMD_CPD,
                source -> EngineAnalysisResult.partial(List.of(FINDING, invalid), null)));

        assertThat(result(report, PMD_CPD).message())
                .isEqualTo("The engine could not complete its analysis. Results may be incomplete. "
                        + "1 invalid finding was discarded.");
    }

    @Test
    void engineReportedFailureCarriesItsMessage() {
        AnalysisResponse report = analyze(
                engine(CUSTOM_LOGIC, source -> EngineAnalysisResult.failed(
                        "The source could not be parsed, so logic checks were not run.")),
                engine(JAVA_COMPILER, source -> EngineAnalysisResult.success(List.of(FINDING))));

        EngineRunResult logic = result(report, CUSTOM_LOGIC);
        assertThat(logic.status()).isEqualTo(EngineAnalysisStatus.FAILED);
        assertThat(logic.findings()).isZero();
        assertThat(logic.message()).isEqualTo("The source could not be parsed, so logic checks were not run.");
        assertThat(report.defects()).extracting(Defect::engine).containsOnly(JAVA_COMPILER);
        assertThat(report.status()).isEqualTo(AnalysisStatus.PARTIAL);
    }

    @Test
    void optionalMessagesFallBackToDefaultsAndAreSanitized() {
        String longMessage = "x".repeat(1_000);
        AnalysisResponse report = analyze(
                engine(JAVA_COMPILER, source -> EngineAnalysisResult.failed(null)),
                engine(CUSTOM_LOGIC, source -> EngineAnalysisResult.skipped("  Not\navailable\tin this\u0000runtime. ")),
                engine(PMD_CPD, source -> EngineAnalysisResult.failed(longMessage)));

        assertThat(result(report, JAVA_COMPILER).message()).isEqualTo("The engine could not analyze this source.");
        assertThat(result(report, CUSTOM_LOGIC).message()).isEqualTo("Not available in this runtime.");
        assertThat(result(report, PMD_CPD).message()).hasSize(300).endsWith("...");
        assertThat(result(report, CUSTOM_LOGIC).status()).isEqualTo(EngineAnalysisStatus.SKIPPED);
        assertThat(report.metrics().skippedEngines()).isEqualTo(1);
        assertThat(report.metrics().failedEngines()).isEqualTo(2);
    }

    @Test
    void thrownExceptionsNeverReachTheApiMessage() {
        AnalysisResponse report = analyze(engine(PMD_CPD, source -> {
            throw new IllegalStateException("java.io.IOException: C:/server/rules.xml password=123");
        }));

        assertThat(result(report, PMD_CPD).status()).isEqualTo(EngineAnalysisStatus.FAILED);
        assertThat(result(report, PMD_CPD).message()).doesNotContain("IOException", "C:/", "password");
    }

    @Test
    void oneFailingEngineDoesNotStopTheOthers() {
        AnalysisResponse report = analyze(
                engine(JAVA_COMPILER, source -> EngineAnalysisResult.success(List.of(
                        defect("Missing semicolon", DefectType.SYNTAX, Severity.HIGH, 2, "Add a semicolon.")))),
                engine(CUSTOM_LOGIC, source -> {
                    throw new RuntimeException("parser crashed");
                }),
                engine(PMD_CPD, source -> EngineAnalysisResult.partial(List.of(FINDING), "Only CPD ran.")));

        assertThat(report.engineResults()).extracting(EngineRunResult::status).containsExactly(
                EngineAnalysisStatus.SUCCESS, EngineAnalysisStatus.FAILED, EngineAnalysisStatus.PARTIAL);
        assertThat(report.defects()).extracting(Defect::engine).containsExactlyInAnyOrder(JAVA_COMPILER, PMD_CPD);
    }

    @Test
    void serviceAttributionOverridesEngineSuppliedAttribution() {
        AnalysisResponse report = analyze(engine(CUSTOM_LOGIC,
                source -> EngineAnalysisResult.success(List.of(FINDING.withEngine(PMD_CPD)))));

        assertThat(report.defects()).extracting(Defect::engine).containsOnly(CUSTOM_LOGIC);
    }

    @Test
    void anEngineOverridingNeitherAnalysisMethodFailsWithoutCrashing() {
        CodeAnalyzer incomplete = new CodeAnalyzer() {
            @Override
            public DetectionEngine engine() {
                return PMD_CPD;
            }

            @Override
            public boolean isImplemented() {
                return true;
            }
        };

        AnalysisResponse report = analyze(incomplete);

        assertThat(result(report, PMD_CPD).status()).isEqualTo(EngineAnalysisStatus.FAILED);
    }

    // ---- No status leaks between requests ----------------------------------------------------------

    @Test
    void aFailureInOneRequestDoesNotAffectTheNext() {
        var calls = new AtomicInteger();
        var service = new AnalysisService(List.of(engine(PMD_CPD, source -> {
            if (calls.incrementAndGet() == 1) throw new IllegalStateException("first call fails");
            return EngineAnalysisResult.success(List.of());
        })));

        AnalysisResponse first = service.analyze(new AnalysisRequest("Main.java", SOURCE));
        AnalysisResponse second = service.analyze(new AnalysisRequest("Main.java", SOURCE));

        assertThat(result(first, PMD_CPD).status()).isEqualTo(EngineAnalysisStatus.FAILED);
        assertThat(result(second, PMD_CPD).status()).isEqualTo(EngineAnalysisStatus.SUCCESS);
        assertThat(first.engineResults()).isNotSameAs(second.engineResults());
    }

    @Test
    void concurrentRequestsKeepTheirOwnStatusesAndFindings() throws Exception {
        // The engine's status depends on its input: sources containing "broken" fail, others succeed with one
        // finding on line 1 named after the request.
        var service = new AnalysisService(List.of(engine(CUSTOM_LOGIC, source -> source.contains("broken")
                ? EngineAnalysisResult.failed("Could not parse.")
                : EngineAnalysisResult.success(List.of(defect(source.trim(), DefectType.LOGIC, Severity.LOW, 1,
                "Finding for " + source.trim()))))));
        int requests = 40;
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(8);
        try {
            var futures = new ArrayList<Future<AnalysisResponse>>();
            for (int i = 0; i < requests; i++) {
                String source = (i % 2 == 0 ? "broken" : "request") + i;
                futures.add(pool.submit((Callable<AnalysisResponse>) () -> {
                    start.await();
                    return service.analyze(new AnalysisRequest("Main.java", source));
                }));
            }
            start.countDown();
            for (int i = 0; i < requests; i++) {
                AnalysisResponse report = futures.get(i).get();
                EngineRunResult logic = result(report, CUSTOM_LOGIC);
                if (i % 2 == 0) {
                    assertThat(logic.status()).isEqualTo(EngineAnalysisStatus.FAILED);
                    assertThat(report.defects()).isEmpty();
                } else {
                    assertThat(logic.status()).isEqualTo(EngineAnalysisStatus.SUCCESS);
                    assertThat(report.defects()).extracting(Defect::name).containsExactly("request" + i);
                }
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void engineComponentsKeepNoMutableInstanceState() {
        for (Class<?> engine : List.of(JavaCompilerAnalyzer.class, CustomLogicAnalyzer.class, PmdCpdAnalyzer.class)) {
            List<String> mutable = Arrays.stream(engine.getDeclaredFields())
                    .filter(field -> !Modifier.isStatic(field.getModifiers()) && !Modifier.isFinal(field.getModifiers()))
                    .map(Field::getName).toList();
            assertThat(mutable).as("non-final instance fields in singleton engine %s", engine.getSimpleName())
                    .isEmpty();
        }
    }

    // ---- Helpers -----------------------------------------------------------------------------------

    /** An engine that reports its own status through {@code analyzeWithStatus}. */
    private static CodeAnalyzer engine(DetectionEngine id, Function<String, EngineAnalysisResult> behavior) {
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
            public EngineAnalysisResult analyzeWithStatus(String fileName, String sourceCode) {
                return behavior.apply(sourceCode);
            }
        };
    }

    private static AnalysisResponse analyze(CodeAnalyzer... engines) {
        return new AnalysisService(List.of(engines)).analyze(new AnalysisRequest("Main.java", SOURCE));
    }

    private static EngineRunResult result(AnalysisResponse report, DetectionEngine engine) {
        return report.engineResults().stream().filter(r -> r.engine() == engine).findFirst().orElseThrow();
    }
}
