package com.codequality.checker.analyzer.pmd;

import static com.codequality.checker.analyzer.pmd.PmdCpdDuplicationTests.block;
import static com.codequality.checker.analyzer.pmd.PmdCpdDuplicationTests.repeated;
import static com.codequality.checker.analyzer.pmd.PmdCpdOutcomeTests.mixedSource;
import static com.codequality.checker.analyzer.pmd.PmdCpdOutcomeTests.withStages;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.codequality.checker.analyzer.EngineAnalysisResult;
import com.codequality.checker.analyzer.EngineAnalysisStatus;
import com.codequality.checker.model.Defect;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PmdCpdStatusTests {
    private static final String FILE = "Example.JAVA";
    private static final String CLEAN = "class Clean {}";
    private static final String DUPLICATED = repeated(block("accept", 0, "counter + 7"), 2);
    private static final String UNUSED_FIELD = "class Example { private int spare; }";
    private static final String BROKEN = "class Broken { void run( { }";
    private static final String PRIVATE_DETAILS = "submittedSecret at C:\\internal\\parser";
    private static final String CPD_FAILED = "Duplicate code checks could not be completed; PMD rule findings are included.";
    private static final String PMD_PARSE_FAILED =
            "PMD rules were not applied because the source could not be parsed; duplication results are included.";
    private static final String BOTH_FAILED = "PMD rules and duplicate code checks could not be completed.";
    private final PmdCpdAnalyzer analyzer = new PmdCpdAnalyzer();

    @Test
    void returnsSuccessWithAllBothStagesFindings() {
        String source = mixedSource();
        var result = analyzer.analyzeWithStatus(FILE, source);

        assertResult(result, EngineAnalysisStatus.SUCCESS, null);
        assertThat(result.defects()).hasSize(11)
                .usingRecursiveFieldByFieldElementComparatorIgnoringFields("id")
                .containsExactlyElementsOf(analyzer.analyze(FILE, source));
        assertThat(result.defects()).extracting(Defect::name)
                .contains("Duplicate code block", "Unused local variable", "Unused private field", "Empty conditional branch",
                        "Poor method naming convention", "Excessive nested conditional statements", "Long method",
                        "Excessive method parameters", "Missing documentation", "Insufficient documentation");
    }

    @Test
    void returnsSuccessWithNoFindingsWhenBothStagesComplete() {
        var result = analyzer.analyzeWithStatus(FILE, CLEAN);

        assertResult(result, EngineAnalysisStatus.SUCCESS, null);
        assertThat(result.defects()).isEmpty();
        assertThat(analyzer.isImplemented()).isFalse();
    }

    @Test
    void returnsPartialWithPmdFindingsAfterCpdFailure() {
        var failingCpd = withStages(() -> analyzer.analyzePmd(FILE, UNUSED_FIELD), () -> { throw failure(); });

        var result = failingCpd.analyzeWithStatus(FILE, UNUSED_FIELD);

        assertResult(result, EngineAnalysisStatus.PARTIAL, CPD_FAILED);
        assertThat(result.defects()).extracting(Defect::name).containsExactly("Unused private field");
    }

    @Test
    void returnsPartialWithRealCpdFindingsAfterPmdParseFailure() {
        var result = analyzer.analyzeWithStatus(FILE, DUPLICATED + BROKEN);

        assertResult(result, EngineAnalysisStatus.PARTIAL, PMD_PARSE_FAILED);
        assertThat(result.defects()).singleElement().satisfies(defect ->
                assertThat(defect.description()).isEqualTo(
                        PmdCpdDuplicationTests.description(30, 2, "4:9-10:28, 15:9-21:28")));
    }

    @Test
    void returnsPartialWithGenericMessageAfterNonParsePmdFailure() {
        var failingPmd = withStages(() -> { throw failure(); }, () -> analyzer.analyzeCpd(FILE, DUPLICATED));

        var result = failingPmd.analyzeWithStatus(FILE, DUPLICATED);

        assertResult(result, EngineAnalysisStatus.PARTIAL,
                "PMD rules could not be completed; duplication results are included.");
        assertThat(result.defects()).extracting(Defect::name).containsExactly("Duplicate code block");
    }

    @Test
    void returnsFailedForRealCpdLexerFailureAndPmdFailure() {
        String source = DUPLICATED + "class Broken { String sample = \"unterminated;\n}";

        var result = analyzer.analyzeWithStatus(FILE, source);

        assertResult(result, EngineAnalysisStatus.FAILED, BOTH_FAILED);
        assertThat(result.defects()).isEmpty();
    }

    @Test
    void returnsFailedWithoutTechnicalDetailsWhenBothStagesThrow() {
        var bothFail = withStages(() -> { throw failure(); }, () -> { throw failure(); });

        var result = bothFail.analyzeWithStatus(FILE, CLEAN);

        assertResult(result, EngineAnalysisStatus.FAILED, BOTH_FAILED);
        assertThat(result.defects()).isEmpty();
    }

    @Test
    void returnsEmptyPartialWhenPmdSucceedsWithoutFindingsAndCpdFails() {
        var failingCpd = withStages(() -> analyzer.analyzePmd(FILE, CLEAN), () -> { throw failure(); });

        var result = failingCpd.analyzeWithStatus(FILE, CLEAN);

        assertResult(result, EngineAnalysisStatus.PARTIAL, CPD_FAILED);
        assertThat(result.defects()).isEmpty();
    }

    @Test
    void returnsEmptyPartialWhenCpdSucceedsWithoutFindingsAndPmdFails() {
        var result = analyzer.analyzeWithStatus(FILE, BROKEN);

        assertResult(result, EngineAnalysisStatus.PARTIAL, PMD_PARSE_FAILED);
        assertThat(result.defects()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void retainsUsableFindingsFromIncompleteCpdCoverage(boolean pmdCompletes) {
        var cpd = analyzer.analyzeCpd(FILE, DUPLICATED);
        var incompleteCpd = new PmdCpdOutcome.Stage(cpd.findings(), failure());
        var incomplete = withStages(() -> {
            if (!pmdCompletes) {
                throw failure();
            }
            return analyzer.analyzePmd(FILE, UNUSED_FIELD);
        }, () -> incompleteCpd);

        var result = incomplete.analyzeWithStatus(FILE, DUPLICATED);

        String message = pmdCompletes
                ? "Duplicate code checks could not be completed; PMD rule findings and available duplication results are included."
                : "PMD rules and duplicate code checks could not be completed; available findings are included.";
        assertResult(result, EngineAnalysisStatus.PARTIAL, message);
        assertThat(result.defects()).containsAll(cpd.findings());
        assertThat(result.defects()).hasSize(pmdCompletes ? 2 : 1);
    }

    @Test
    void isolatesRepeatedAndConcurrentStatusCalls() throws Exception {
        var start = new CyclicBarrier(2);
        var first = analyzer.analyzeWithStatus("First.java", DUPLICATED);
        assertResult(first, EngineAnalysisStatus.SUCCESS, null);
        assertThat(first.defects()).singleElement().satisfies(defect ->
                assertThat(defect.fileName()).isEqualTo("First.java"));

        try (var workers = Executors.newFixedThreadPool(2)) {
            var partial = workers.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return analyzer.analyzeWithStatus("Partial.java", DUPLICATED + BROKEN);
            });
            var clean = workers.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return analyzer.analyzeWithStatus("Clean.java", CLEAN);
            });
            var partialResult = partial.get(20, TimeUnit.SECONDS);
            assertResult(partialResult, EngineAnalysisStatus.PARTIAL, PMD_PARSE_FAILED);
            assertThat(partialResult.defects()).singleElement().satisfies(defect ->
                    assertThat(defect.fileName()).isEqualTo("Partial.java"));
            var cleanResult = clean.get(20, TimeUnit.SECONDS);
            assertResult(cleanResult, EngineAnalysisStatus.SUCCESS, null);
            assertThat(cleanResult.defects()).isEmpty();
        }

        var repeated = analyzer.analyzeWithStatus("First.java", DUPLICATED);
        assertResult(repeated, EngineAnalysisStatus.SUCCESS, null);
        assertThat(repeated.defects()).usingRecursiveFieldByFieldElementComparatorIgnoringFields("id")
                .containsExactlyElementsOf(first.defects());
        assertThat(repeated.defects().getFirst().id()).isNotEqualTo(first.defects().getFirst().id());
    }

    @Test
    void propagatesCancellationAndJvmErrorsThroughTheStatusApi() {
        var cancellation = new CancellationException("Fixture cancellation");
        var cancelled = withStages(() -> { throw cancellation; }, () -> { throw new AssertionError("CPD started"); });
        assertThatThrownBy(() -> cancelled.analyzeWithStatus(FILE, CLEAN)).isSameAs(cancellation);

        var fatal = new LinkageError("Fixture JVM error");
        var failed = withStages(List::of, () -> { throw fatal; });
        assertThatThrownBy(() -> failed.analyzeWithStatus(FILE, CLEAN)).isSameAs(fatal);
    }

    @Test
    void preservesTheInterruptFlagAndStopsBeforeCpd() {
        var interrupted = withStages(() -> {
            Thread.currentThread().interrupt();
            return List.of();
        }, () -> { throw new AssertionError("CPD started"); });

        try {
            assertThatThrownBy(() -> interrupted.analyzeWithStatus(FILE, CLEAN)).isInstanceOf(CancellationException.class);
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            Thread.interrupted();
        }
    }

    private static void assertResult(EngineAnalysisResult result, EngineAnalysisStatus status, String message) {
        assertThat(result.status()).isEqualTo(status);
        assertThat(result.message()).isEqualTo(message);
        assertThat(result.defects()).allSatisfy(defect -> assertThat(defect.engine()).isNull());
    }

    private static IllegalStateException failure() {
        return new IllegalStateException(PRIVATE_DETAILS, new IllegalArgumentException("secret cause"));
    }
}
