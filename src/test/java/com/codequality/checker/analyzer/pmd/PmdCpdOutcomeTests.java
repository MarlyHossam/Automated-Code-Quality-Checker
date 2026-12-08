package com.codequality.checker.analyzer.pmd;

import static com.codequality.checker.analyzer.pmd.PmdCpdDuplicationTests.block;
import static com.codequality.checker.analyzer.pmd.PmdCpdDuplicationTests.description;
import static com.codequality.checker.analyzer.pmd.PmdCpdDuplicationTests.repeated;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.DetectionEngine;
import com.codequality.checker.model.Severity;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import net.sourceforge.pmd.lang.ast.LexException;
import net.sourceforge.pmd.lang.ast.ParseException;
import org.junit.jupiter.api.Test;

class PmdCpdOutcomeTests {
    private static final String FILE_NAME = "Mixed.JAVA";
    private static final String CLEAN = "class Clean {}";
    private static final String DUPLICATE = repeated(block("accept", 0, "counter + 7"), 2);
    private static final String PRIVATE_DETAIL = "fixture input and internal file path";
    private final PmdCpdAnalyzer analyzer = new PmdCpdAnalyzer();

    @Test
    void exposesBothSuccessfulStagesAndPreservesAllEarlierRules() {
        String source = mixedSource();
        var outcome = analyzer.analyzeStages(FILE_NAME, source);

        assertThat(outcome.completed()).isTrue();
        assertThat(outcome.partial()).isFalse();
        assertThat(outcome.message()).isNull();
        assertThat(outcome.pmd().failure()).isNull();
        assertThat(outcome.cpd().failure()).isNull();
        assertThat(outcome.pmd().findings())
                .extracting(Defect::name, Defect::category, Defect::severity, Defect::lineNumber, Defect::columnNumber)
                .containsExactlyInAnyOrder(
                        tuple("Unused private field", DefectType.VARIABLE_DATA, Severity.LOW, 2, 17),
                        tuple("Poor method naming convention", DefectType.MAINTAINABILITY, Severity.LOW, 3, 17),
                        tuple("Long method", DefectType.MAINTAINABILITY, Severity.MEDIUM, 3, 17),
                        tuple("Excessive method parameters", DefectType.MAINTAINABILITY, Severity.MEDIUM, 3, 22),
                        tuple("Missing documentation", DefectType.MAINTAINABILITY, Severity.LOW, 3, 17),
                        tuple("Unused local variable", DefectType.VARIABLE_DATA, Severity.LOW, 4, 13),
                        tuple("Poor local variable naming convention", DefectType.MAINTAINABILITY, Severity.LOW, 4, 13),
                        tuple("Empty conditional branch", DefectType.LOGIC, Severity.MEDIUM, 7, 17),
                        tuple("Excessive nested conditional statements", DefectType.MAINTAINABILITY, Severity.MEDIUM, 7, 17),
                        tuple("Insufficient documentation", DefectType.MAINTAINABILITY, Severity.LOW, 13, 17));
        assertThat(outcome.cpd().findings()).singleElement().satisfies(defect -> {
            assertThat(defect.name()).isEqualTo("Duplicate code block");
            assertThat(defect.category()).isEqualTo(DefectType.MAINTAINABILITY);
            assertThat(defect.severity()).isEqualTo(Severity.MEDIUM);
            assertThat(defect.lineNumber()).isEqualTo(18);
            assertThat(defect.columnNumber()).isEqualTo(9);
            assertThat(defect.description()).isEqualTo(description(30, 2, "18:9-24:28, 29:9-35:28"));
        });
        assertThat(outcome.findings()).hasSize(11).allSatisfy(defect -> {
            assertThat(defect.fileName()).isEqualTo(FILE_NAME);
            assertThat(defect.engine()).isEqualTo(DetectionEngine.PMD_CPD);
            assertThat(defect.suggestedSolution()).isNotBlank();
        }).extracting(Defect::id).doesNotContainNull().doesNotHaveDuplicates();

        assertThat(analyzer.analyze(FILE_NAME, source)).usingRecursiveFieldByFieldElementComparatorIgnoringFields("id")
                .containsExactlyElementsOf(outcome.findings());
        assertThat(analyzer.analyze(FILE_NAME, CLEAN)).isEmpty();
        assertThat(analyzer.analyze(FILE_NAME, source)).usingRecursiveFieldByFieldElementComparatorIgnoringFields("id")
                .containsExactlyElementsOf(outcome.findings());
    }

    @Test
    void preservesPmdFindingsWhenCpdThrowsUnexpectedly() {
        var failure = new IllegalStateException(PRIVATE_DETAIL);
        var analyzer = withStages(() -> this.analyzer.analyzePmd(FILE_NAME, "class Example { private int spare; }"),
                () -> { throw failure; });

        var outcome = analyzer.analyzeStages(FILE_NAME, CLEAN);

        assertThat(outcome.completed()).isFalse();
        assertThat(outcome.partial()).isTrue();
        assertThat(outcome.cpd().failure()).isSameAs(failure);
        assertThat(outcome.findings()).containsExactlyElementsOf(outcome.pmd().findings())
                .extracting(Defect::name).containsExactly("Unused private field");
        assertThat(outcome.message()).isEqualTo("Duplicate code checks could not be completed; PMD rule findings are included.");
        assertThatThrownBy(() -> analyzer.analyze(FILE_NAME, CLEAN))
                .isInstanceOf(PmdAnalysisException.class)
                .hasMessage("Duplicate code checks could not be completed.")
                .hasCause(failure);
    }

    @Test
    void retainsRealDuplicationWhenPmdCannotParseTokenizableSource() {
        String broken = DUPLICATE + "class Broken { void run( { }";
        var outcome = analyzer.analyzeStages(FILE_NAME, broken);

        assertThat(outcome.completed()).isFalse();
        assertThat(outcome.partial()).isTrue();
        assertThat(outcome.pmdParseFailed()).isTrue();
        assertThat(outcome.pmd().findings()).isEmpty();
        assertThat(outcome.pmd().failure()).hasCauseInstanceOf(ParseException.class);
        assertThat(outcome.cpd().completed()).isTrue();
        assertThat(outcome.findings()).singleElement().satisfies(defect ->
                assertThat(defect.description()).isEqualTo(description(30, 2, "4:9-10:28, 15:9-21:28")));
        assertThat(outcome.message())
                .isEqualTo("PMD rules were not applied because the source could not be parsed; duplication results are included.");
        assertThatThrownBy(() -> analyzer.analyze(FILE_NAME, broken))
                .isInstanceOf(PmdAnalysisException.class)
                .hasMessage("PMD could not analyze the Java source.")
                .hasCauseInstanceOf(ParseException.class);
    }

    @Test
    void usesGenericDiagnosticForNonParsePmdFailureAndRetainsDuplication() {
        var unexpected = new IllegalStateException(PRIVATE_DETAIL);
        var analyzer = withStages(() -> { throw unexpected; }, () -> this.analyzer.analyzeCpd(FILE_NAME, DUPLICATE));

        var outcome = analyzer.analyzeStages(FILE_NAME, DUPLICATE);

        assertThat(outcome.partial()).isTrue();
        assertThat(outcome.pmdParseFailed()).isFalse();
        assertThat(outcome.pmd().failure()).isSameAs(unexpected);
        assertThat(outcome.findings()).containsExactlyElementsOf(outcome.cpd().findings()).hasSize(1);
        assertThat(outcome.message()).isEqualTo("PMD rules could not be completed; duplication results are included.");
        assertThatThrownBy(() -> analyzer.analyze(FILE_NAME, DUPLICATE))
                .isInstanceOf(PmdAnalysisException.class).hasMessage("PMD rules could not be completed.")
                .hasCause(unexpected);
    }

    @Test
    void recordsBothFailuresWithoutLeakingTechnicalDetails() {
        var pmdFailure = new IllegalStateException(PRIVATE_DETAIL);
        var cpdFailure = new IllegalArgumentException(PRIVATE_DETAIL);
        var analyzer = withStages(() -> { throw pmdFailure; }, () -> { throw cpdFailure; });

        var outcome = analyzer.analyzeStages(FILE_NAME, CLEAN);

        assertThat(outcome.completed()).isFalse();
        assertThat(outcome.partial()).isFalse();
        assertThat(outcome.findings()).isEmpty();
        assertThat(outcome.pmd().failure()).isSameAs(pmdFailure);
        assertThat(outcome.cpd().failure()).isSameAs(cpdFailure);
        assertThat(outcome.message()).isEqualTo("PMD rules and duplicate code checks could not be completed.");
        assertThatThrownBy(() -> analyzer.analyze(FILE_NAME, CLEAN))
                .isInstanceOf(PmdAnalysisException.class)
                .hasMessage("PMD rules and duplicate code checks could not be completed.");
    }

    @Test
    void retainsSuccessfulEmptyPmdStageWhenCpdFails() {
        var analyzer = withStages(List::of, () -> new PmdCpdOutcome.Stage(List.of(), new IllegalStateException(PRIVATE_DETAIL)));

        var outcome = analyzer.analyzeStages(FILE_NAME, CLEAN);

        assertThat(outcome.pmd().completed()).isTrue();
        assertThat(outcome.cpd().completed()).isFalse();
        assertThat(outcome.findings()).isEmpty();
        assertThat(outcome.partial()).isTrue();
        assertThatThrownBy(() -> analyzer.analyze(FILE_NAME, CLEAN)).hasMessage("Duplicate code checks could not be completed.");
    }

    @Test
    void retainsSuccessfulEmptyCpdStageWhenPmdFails() {
        String broken = "class Broken { void run( { }";
        var outcome = analyzer.analyzeStages(FILE_NAME, broken);

        assertThat(outcome.pmd().completed()).isFalse();
        assertThat(outcome.cpd().completed()).isTrue();
        assertThat(outcome.findings()).isEmpty();
        assertThat(outcome.partial()).isTrue();
        assertThatThrownBy(() -> analyzer.analyze(FILE_NAME, broken)).hasMessage("PMD could not analyze the Java source.");
    }

    @Test
    void treatsTwoSuccessfulEmptyStagesAsComplete() {
        var outcome = analyzer.analyzeStages(FILE_NAME, CLEAN);

        assertThat(outcome.pmd().completed()).isTrue();
        assertThat(outcome.cpd().completed()).isTrue();
        assertThat(outcome.completed()).isTrue();
        assertThat(outcome.partial()).isFalse();
        assertThat(outcome.message()).isNull();
        assertThat(analyzer.analyze(FILE_NAME, CLEAN)).isEmpty();
    }

    @Test
    void treatsLexicalErrorAsCpdFailureAndDiscardsTheSingleFilesTokens() {
        String broken = DUPLICATE + "class Broken { String sample = \"unterminated;\n}";
        var outcome = analyzer.analyzeStages(FILE_NAME, broken);

        assertThat(outcome.pmd().completed()).isFalse();
        assertThat(outcome.cpd().completed()).isFalse();
        assertThat(outcome.cpd().failure()).isInstanceOf(LexException.class);
        assertThat(outcome.cpd().findings()).isEmpty();
        assertThat(outcome.completed()).isFalse();
        assertThat(outcome.partial()).isFalse();
        assertThatThrownBy(() -> analyzer.analyze(FILE_NAME, broken)).isInstanceOf(PmdAnalysisException.class);
    }

    @Test
    void canRepresentUsableFindingsFromAnIncompleteCpdReport() {
        var reportedFindings = analyzer.analyzeCpd(FILE_NAME, DUPLICATE).findings();
        var failure = new IllegalArgumentException(PRIVATE_DETAIL);
        var analyzer = withStages(() -> { throw new IllegalStateException(PRIVATE_DETAIL); },
                () -> new PmdCpdOutcome.Stage(reportedFindings, failure));

        var outcome = analyzer.analyzeStages(FILE_NAME, DUPLICATE);

        assertThat(outcome.completed()).isFalse();
        assertThat(outcome.partial()).isTrue();
        assertThat(outcome.cpd().failure()).isSameAs(failure);
        assertThat(outcome.findings()).containsExactlyElementsOf(reportedFindings).hasSize(1);
        assertThat(outcome.message())
                .isEqualTo("PMD rules and duplicate code checks could not be completed; available findings are included.");
    }

    @Test
    void interruptionBeforePmdPreventsBothStagesFromStarting() {
        var analyzer = withStages(() -> { throw new AssertionError("PMD started"); },
                () -> { throw new AssertionError("CPD started"); });
        Thread.currentThread().interrupt();
        try {
            assertThatThrownBy(() -> analyzer.analyzeStages(FILE_NAME, CLEAN)).isInstanceOf(CancellationException.class);
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void interruptionDuringPmdPreventsTheCpdStageFromStarting() {
        var cpdStarted = new AtomicBoolean();
        var analyzer = withStages(() -> {
            Thread.currentThread().interrupt();
            return List.of();
        }, () -> {
            cpdStarted.set(true);
            return new PmdCpdOutcome.Stage(List.of(), null);
        });
        try {
            assertThatThrownBy(() -> analyzer.analyzeStages(FILE_NAME, CLEAN)).isInstanceOf(CancellationException.class);
            assertThat(cpdStarted.get()).isFalse();
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void propagatesCancellationAndErrorsRatherThanConvertingThemToFailures() {
        var cancellation = new CancellationException("Cancelled");
        var cancelled = withStages(() -> { throw cancellation; }, () -> { throw new AssertionError("CPD started"); });
        assertThatThrownBy(() -> cancelled.analyzeStages(FILE_NAME, CLEAN)).isSameAs(cancellation);

        var error = new LinkageError("CPD fixture error");
        var fatal = withStages(List::of, () -> { throw error; });
        assertThatThrownBy(() -> fatal.analyzeStages(FILE_NAME, CLEAN)).isSameAs(error);
    }

    static String mixedSource() {
        String statements = IntStream.range(0, 55)
                .mapToObj(value -> "System.out.println(first + " + value + ");").collect(Collectors.joining(" "));
        return """
                class EarlierFindings {
                    private int staleField = 3;
                    public void Check(int first, int second, int third, int fourth, int fifth, int sixth, int seventh) {
                        int BadLocal = 1;
                        if (first > 0) {
                            if (second > 0) {
                                if (third > 0) {}
                            }
                        }
                        %s
                    }
                    /** Applies a value. */
                    public void apply(int value) { System.out.println(value); }
                }
                """.formatted(statements) + DUPLICATE;
    }

    private static PmdCpdAnalyzer withStages(Supplier<List<Defect>> pmd, Supplier<PmdCpdOutcome.Stage> cpd) {
        return new PmdCpdAnalyzer() {
            @Override
            List<Defect> analyzePmd(String fileName, String sourceCode) {
                return pmd.get();
            }

            @Override
            PmdCpdOutcome.Stage analyzeCpd(String fileName, String sourceCode) {
                return cpd.get();
            }
        };
    }
}
