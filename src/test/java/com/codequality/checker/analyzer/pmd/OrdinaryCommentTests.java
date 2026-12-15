package com.codequality.checker.analyzer.pmd;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.codequality.checker.analyzer.EngineAnalysisStatus;
import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.Severity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class OrdinaryCommentTests {
    private final PmdCpdAnalyzer analyzer = new PmdCpdAnalyzer();

    @ParameterizedTest
    @ValueSource(strings = {"//", "// \t", "// tOdO", "// FIXME :", "/**/", "/* \t */",
            "/*\r\n     * \r\n     */", "/*\n     * TODO:\n     */"})
    void reportsOneFindingAtTheOpeningDelimiter(String comment) {
        var outcome = analyzer.analyzeWithStatus("Notes.JAVA", "class Notes {\r\n    " + comment + "\r\n}\r\n");

        assertThat(outcome.status()).isEqualTo(EngineAnalysisStatus.SUCCESS);
        assertThat(outcome.defects()).singleElement().satisfies(finding -> {
            assertThat(finding.name()).isEqualTo("Insufficient comment");
            assertThat(finding.category()).isEqualTo(DefectType.MAINTAINABILITY);
            assertThat(finding.severity()).isEqualTo(Severity.LOW);
            assertThat(finding.fileName()).isEqualTo("Notes.JAVA");
            assertThat(finding.lineNumber()).isEqualTo(2);
            assertThat(finding.columnNumber()).isEqualTo(5);
            assertThat(finding.description()).isEqualTo("This comment is empty or contains only a TODO or FIXME marker.");
            assertThat(finding.suggestedSolution()).isEqualTo("Explain the purpose of the comment or remove it.");
            assertThat(finding.engine()).isNull();
        });
    }

    @Test
    void leavesExplanatoryNotesScannerDirectivesAndLiteralTextAlone() {
        assertThat(analyzer.analyze("Notes.java", """
                /** Explains the sample. */
                public class Notes {
                    // TODO: Verify rounding with the next data set.
                    /* FIXME
                     * The vendor sends prices in cents.
                     */
                    // TODOable is an identifier used by the vendor.
                    // CPD-OFF
                    String sample() { return "// TODO"; }
                    String rawSample() { return \"""
                        /* FIXME */
                        \"""; }
                    // CPD-ON
                    int twice(int value) { return value * 2; }
                }
                """)).isEmpty();
    }

    @Test
    void preservesBothFindingsFromTheOriginalDocumentationAudit() {
        var findings = analyzer.analyze("Docs.java", """
                public class Docs {
                    /** Adds a number. */
                    public int add(int value) { return value + 1; }
                }
                """);

        assertThat(findings).extracting(Defect::name, Defect::lineNumber, Defect::columnNumber)
                .containsExactly(tuple("Missing documentation", 1, 8), tuple("Insufficient documentation", 3, 16));
    }

    @Test
    void keepsJavadocAndOrdinaryCommentFindingsSeparate() {
        var findings = analyzer.analyze("Notes.java", """
                /** */
                public class Notes {
                    void run() {
                        /* FIXME */
                    }
                }
                """);

        assertThat(findings).extracting(Defect::name, Defect::lineNumber)
                .containsExactly(tuple("Insufficient documentation", 2), tuple("Insufficient comment", 4));
    }
}
