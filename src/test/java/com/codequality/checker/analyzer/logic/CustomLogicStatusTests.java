package com.codequality.checker.analyzer.logic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.stmt.IfStmt;
import com.codequality.checker.analyzer.EngineAnalysisResult;
import com.codequality.checker.analyzer.EngineAnalysisStatus;
import com.codequality.checker.dto.AnalysisRequest;
import com.codequality.checker.dto.EngineRun;
import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.DetectionEngine;
import com.codequality.checker.model.Severity;
import com.codequality.checker.service.AnalysisService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CustomLogicStatusTests {
    private static final String FILE = "Main.java";
    private static final String CLEAN = "class Main {}";
    private static final String MISSING_SEMICOLON = "class Main { int n = 1 }";
    private static final String UNTERMINATED_STRING = "class Main { String value = \"unterminated;\n}";
    private static final String INCOMPLETE_CLASS = "class Main {";
    private static final String PARSE_FAILURE = "The source could not be parsed, so logic checks were not run.";
    private static final String WITH_FINDINGS = """
            class Main {
                void check(int[] values) {
                    if ((false)) {}
                    for (int i = 0; i <= values.length; i++) {
                        System.out.println(values[i]);
                    }
                    for (int i = 0; i < values.length; i++) {
                        System.out.println(values[i]);
                    }
                    int quotient = 10 / (-0x0);
                    long remainder = 9L % 0b0L;
                    double floatingPoint = 10.0 / 0;
                    int safe = 10 / 2;
                }
            }
            """;

    private final CustomLogicAnalyzer analyzer = new CustomLogicAnalyzer();

    @Test
    void successfulParsePreservesAllLogicFindings() {
        var result = analyzer.analyzeWithStatus(FILE, WITH_FINDINGS);

        assertThat(result.status()).isEqualTo(EngineAnalysisStatus.SUCCESS);
        assertThat(result.message()).isNull();
        assertThat(result.defects()).allSatisfy(finding -> {
            assertThat(finding.engine()).isNull();
            assertThat(finding.fileName()).isEqualTo(FILE);
            assertThat(finding.category()).isEqualTo(DefectType.LOGIC);
        }).extracting(Defect::name, Defect::severity, Defect::lineNumber, Defect::columnNumber,
                Defect::description, Defect::suggestedSolution).containsExactly(
                tuple("Constant condition", Severity.LOW, 3, 13, "This if condition is always false.",
                        "Use a condition that can vary, or keep only the branch that can run."),
                tuple("Potential array index out of bounds", Severity.MEDIUM, 4, 25,
                        "The loop can index the array at its length, which is past the last valid index.",
                        "Use < instead of <= to stop before the index reaches the array length."),
                tuple("Division by zero", Severity.HIGH, 10, 29,
                        "This integer division or remainder uses a zero divisor.",
                        "Replace the divisor with a nonzero value."),
                tuple("Division by zero", Severity.HIGH, 11, 31,
                        "This integer division or remainder uses a zero divisor.",
                        "Replace the divisor with a nonzero value."));
    }

    @Test
    void successfulCleanParseReturnsAnEmptySuccess() {
        assertThat(analyzer.analyzeWithStatus(FILE, CLEAN)).isEqualTo(EngineAnalysisResult.success(List.of()));
    }

    @ParameterizedTest
    @ValueSource(strings = {MISSING_SEMICOLON, UNTERMINATED_STRING, INCOMPLETE_CLASS})
    void unsuccessfulParsingReturnsFailureWithNoFindings(String source) {
        assertParseFailure(analyzer.analyzeWithStatus(FILE, source));
    }

    @Test
    void analyzesTheIntactConditionInAnAstRecoveredFromASourceWithParseErrors() {
        String source = "class Main { void run() { if (true) {} int value = 1 } }";
        var configuration = new ParserConfiguration().setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_21);
        var recovered = new JavaParser(configuration).parse(source);

        assertThat(recovered.isSuccessful()).isFalse();
        assertThat(recovered.getProblems()).isNotEmpty();
        assertThat(recovered.getResult()).hasValueSatisfying(unit ->
                assertThat(unit.findAll(IfStmt.class)).hasSize(1));
        var result = analyzer.analyzeWithStatus(FILE, source);
        assertThat(result.status()).isEqualTo(EngineAnalysisStatus.PARTIAL);
        assertThat(result.defects()).extracting(Defect::name, Defect::lineNumber, Defect::columnNumber)
                .containsExactly(tuple("Constant condition", 1, source.indexOf("true") + 1));
    }

    @Test
    void legacyAnalysisReturnsTheSameFindingsAndEmptyListForMalformedSource() {
        var statusAware = analyzer.analyzeWithStatus(FILE, WITH_FINDINGS);

        assertThat(analyzer.analyze(FILE, WITH_FINDINGS))
                .usingRecursiveFieldByFieldElementComparatorIgnoringFields("id")
                .containsExactlyElementsOf(statusAware.defects());
        assertThat(analyzer.analyze(FILE, UNTERMINATED_STRING)).isEmpty();
    }

    @Test
    void failedParseDoesNotCarryOverIntoLaterRequests() {
        assertParseFailure(analyzer.analyzeWithStatus(FILE, MISSING_SEMICOLON));
        assertThat(analyzer.analyzeWithStatus(FILE, CLEAN)).isEqualTo(EngineAnalysisResult.success(List.of()));

        var valid = analyzer.analyzeWithStatus(FILE, WITH_FINDINGS);
        assertThat(valid.status()).isEqualTo(EngineAnalysisStatus.SUCCESS);
        assertThat(valid.message()).isNull();
        assertThat(valid.defects()).hasSize(4);
    }

    @Test
    void serviceAttributesValidFindingsAndLeavesFailedAnalysisUnscored() {
        var service = new AnalysisService(List.of(analyzer));
        try {
            var invalid = service.analyze(new AnalysisRequest(FILE, UNTERMINATED_STRING));
            assertThat(invalid.engineRuns()).filteredOn(run -> run.id() == DetectionEngine.CUSTOM_LOGIC)
                    .singleElement().satisfies(run -> {
                        assertThat(run.status()).isEqualTo(EngineRun.Status.FAILED);
                        assertThat(run.defectsFound()).isZero();
                        assertThat(run.message()).isEqualTo(PARSE_FAILURE);
                    });
            assertThat(invalid.defects()).isEmpty();
            assertThat(invalid.qualityScore().score()).isNull();
            assertThat(invalid.qualityScore().partialCoverage()).isTrue();

            var valid = service.analyze(new AnalysisRequest(FILE, WITH_FINDINGS));
            assertThat(valid.defects()).hasSize(4)
                    .extracting(Defect::engine).containsOnly(DetectionEngine.CUSTOM_LOGIC);
        } finally {
            service.destroy();
        }
    }

    private static void assertParseFailure(EngineAnalysisResult result) {
        assertThat(result.status()).isEqualTo(EngineAnalysisStatus.FAILED);
        assertThat(result.defects()).isEmpty();
        assertThat(result.message()).isEqualTo(PARSE_FAILURE);
    }
}
