package com.codequality.checker.analyzer.logic;

import static com.codequality.checker.dto.EngineRun.Status.*;
import static com.codequality.checker.model.DefectType.*;
import static com.codequality.checker.model.DetectionEngine.*;
import static com.codequality.checker.model.Severity.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.codequality.checker.analyzer.compiler.JavaCompilerAnalyzer;
import com.codequality.checker.analyzer.pmd.PmdCpdAnalyzer;
import com.codequality.checker.dto.AnalysisRequest;
import com.codequality.checker.dto.AnalysisResponse;
import com.codequality.checker.dto.EngineRun;
import com.codequality.checker.dto.QualityScore;
import com.codequality.checker.model.Defect;
import com.codequality.checker.service.AnalysisService;
import java.util.List;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class CustomLogicRecoveryIntegrationTests {
    private static final String SAMPLE = """
            public class LogicSample {
                void checkOrder(int[] quantities) {
                    if (false) {
                        System.out.println("Checking order");
                    }
                    for (int item = 0; item <= quantities.length; item++) {
                        System.out.println(quantities[item]);
                    }
                    int pricePerItem = 100 / 0;
                    int remainingItems = 10 % 0;
                }
            }""";
    private static final Tuple CONDITION = tuple("Constant condition", LOGIC, LOW, CUSTOM_LOGIC, 3, 13);
    private static final Tuple ARRAY = tuple("Potential array index out of bounds", LOGIC, MEDIUM, CUSTOM_LOGIC, 6, 28);
    private static final Tuple DIVISION = tuple("Division by zero", LOGIC, HIGH, CUSTOM_LOGIC, 9, 34);
    private final AnalysisService service = new AnalysisService(List.of(
            new JavaCompilerAnalyzer(), new CustomLogicAnalyzer(), new PmdCpdAnalyzer()));

    @AfterEach
    void closeService() {
        service.destroy();
    }

    private static Tuple semicolon(int line, int column) {
        return tuple("Missing Semicolon", SYNTAX, HIGH, JAVA_COMPILER, line, column);
    }

    private void check(String source, QualityScore score, Tuple... expected) {
        AnalysisResponse report = service.analyze(new AnalysisRequest("LogicSample.java", source));
        var status = score.partialCoverage() ? PARTIAL : COMPLETED;
        assertThat(report.engineRuns()).extracting(EngineRun::id, EngineRun::status)
                .containsExactlyInAnyOrder(tuple(JAVA_COMPILER, status), tuple(CUSTOM_LOGIC, status), tuple(PMD_CPD, status));
        assertThat(report.totalDefects()).isEqualTo(expected.length);
        assertThat(report.duplicatesRemoved()).isZero();
        assertThat(report.defects()).extracting(Defect::name, Defect::category, Defect::severity,
                Defect::engine, Defect::lineNumber, Defect::columnNumber).containsExactlyInAnyOrder(expected);
        assertThat(report.qualityScore()).isEqualTo(score);
    }

    @Test
    void caseAComplete() {
        check(SAMPLE, new QualityScore(67, "D", 33, false), CONDITION, ARRAY, DIVISION,
                tuple("Division by zero", LOGIC, HIGH, CUSTOM_LOGIC, 10, 35),
                tuple("Missing documentation", MAINTAINABILITY, LOW, PMD_CPD, 1, 8),
                tuple("Unused local variable", VARIABLE_DATA, LOW, PMD_CPD, 9, 13),
                tuple("Unused local variable", VARIABLE_DATA, LOW, PMD_CPD, 10, 13));
    }

    @Test
    void caseBOnlyIntactDivisionSurvives() {
        check(SAMPLE.replace("% 0;", "% 0"), new QualityScore(73, null, 27, true),
                CONDITION, ARRAY, DIVISION, semicolon(10, 36));
    }

    @Test
    void caseCConditionSurvivesDamageInItsBody() {
        String source = SAMPLE.replace("order\");", "order\")").replace("/ 0;", "/ 0").replace("% 0;", "% 0");
        check(source, new QualityScore(63, null, 37, true), CONDITION, ARRAY,
                semicolon(4, 49), semicolon(9, 35), semicolon(10, 36));
    }

    @Test
    void sameLineKeepsBothEngineLocations() {
        String source = "class LogicSample { void m(){ if(false){} int x=1 } }";
        check(source, new QualityScore(88, null, 12, true),
                tuple("Constant condition", LOGIC, LOW, CUSTOM_LOGIC, 1, source.indexOf("false") + 1),
                semicolon(1, source.indexOf("1") + 2));
    }
}
