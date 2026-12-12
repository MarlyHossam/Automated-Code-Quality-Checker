package com.codequality.checker.analyzer.compiler;

import static com.codequality.checker.model.DefectType.LOGIC;
import static com.codequality.checker.model.DefectType.VARIABLE_DATA;
import static com.codequality.checker.model.DetectionEngine.*;
import static com.codequality.checker.model.Severity.HIGH;
import static com.codequality.checker.model.Severity.LOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.codequality.checker.analyzer.logic.CustomLogicAnalyzer;
import com.codequality.checker.analyzer.pmd.PmdCpdAnalyzer;
import com.codequality.checker.dto.AnalysisRequest;
import com.codequality.checker.dto.EngineRun;
import com.codequality.checker.model.Defect;
import com.codequality.checker.service.AnalysisService;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class UnsafeTypeConversionIntegrationTests {
    private final AnalysisService service = new AnalysisService(List.of(
            new JavaCompilerAnalyzer(), new CustomLogicAnalyzer(), new PmdCpdAnalyzer()));

    @AfterAll
    void close() {
        service.destroy();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "return (byte)300;                              |1|false|false|false",
            "return (byte)100;                              |0|false|false|false",
            "return (byte)input;                            |0|false|false|false",
            "return 300;                                    |0|true |false|false",
            "return input > 0 ? (byte)300 : (byte)300;      |2|false|false|false",
            "if(true){input++;} return (byte)300;           |1|false|true |false",
            "int spare=1; return (byte)300;                 |1|false|false|true",
            "int spare=1; if(true){input++;} return (byte)300;|1|false|true|true"
    })
    void reportsIndependentFindings(String body, int casts, boolean illegal, boolean logic, boolean pmd) {
        String java = "class Sample { byte check(int input) {\n    " + body + "\n} }";
        var report = service.analyze(new AnalysisRequest("Sample.java", java));
        assertThat(report.engineRuns()).hasSize(3).allSatisfy(run ->
                assertThat(run.status()).isEqualTo(EngineRun.Status.COMPLETED));
        assertThat(report.duplicatesRemoved()).isZero();
        int count = casts + (illegal ? 1 : 0) + (logic ? 1 : 0) + (pmd ? 1 : 0);
        assertThat(report.totalDefects()).isEqualTo(count);
        assertThat(report.defects()).hasSize(count).allSatisfy(d -> {
            assertThat(d.lineNumber()).isEqualTo(2);
            assertThat(d.fileName()).isEqualTo("Sample.java");
        });
        var findings = assertThat(report.defects()).extracting(Defect::engine, Defect::name,
                Defect::category, Defect::severity, Defect::columnNumber);
        int offset = -1;
        for (int i = 0; i < casts; i++) {
            offset = body.indexOf("(byte)", offset + 1);
            findings.contains(tuple(JAVA_COMPILER, "Unsafe Type Conversion", VARIABLE_DATA, HIGH, offset + 5));
        }
        if (illegal) findings.contains(tuple(JAVA_COMPILER, "Incompatible Types", VARIABLE_DATA, HIGH,
                body.indexOf("300") + 5));
        if (logic) findings.contains(tuple(CUSTOM_LOGIC, "Constant condition", LOGIC, LOW, body.indexOf("true") + 5));
        if (pmd) findings.contains(tuple(PMD_CPD, "Unused local variable", VARIABLE_DATA, LOW, body.indexOf("spare") + 5));
    }
}
