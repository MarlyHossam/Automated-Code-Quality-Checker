package com.codequality.checker.analyzer.pmd;

import static com.codequality.checker.analyzer.pmd.PmdCpdDuplicationTests.block;
import static com.codequality.checker.analyzer.pmd.PmdCpdDuplicationTests.description;
import static com.codequality.checker.analyzer.pmd.PmdCpdDuplicationTests.independentGroups;
import static com.codequality.checker.analyzer.pmd.PmdCpdDuplicationTests.repeated;
import static com.codequality.checker.analyzer.pmd.PmdCpdOutcomeTests.mixedSource;
import static com.codequality.checker.analyzer.pmd.PmdCpdOutcomeTests.withStages;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.codequality.checker.analyzer.CodeAnalyzer;
import com.codequality.checker.analyzer.EngineAnalysisResult;
import com.codequality.checker.dto.AnalysisRequest;
import com.codequality.checker.dto.AnalysisResponse;
import com.codequality.checker.dto.EngineRun;
import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DetectionEngine;
import com.codequality.checker.service.AnalysisService;
import com.codequality.checker.service.ReportPdfService;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;

class PmdCpdServiceTests {
    private static final String FILE = "Example.java";
    private static final String DUPLICATE = "Duplicate code block";
    private static final String THIRTY = block("accept", 0, "counter + 7");
    private static final String BROKEN = "class Broken { void run( { }";
    private static final String PMD_PARSE_FAILED =
            "PMD rules were not applied because the source could not be parsed; duplication results are included.";
    private final PmdCpdAnalyzer analyzer = new PmdCpdAnalyzer();

    @Test
    void serviceAttributesBothStagesAndPreservesDifferentRulesAtTheSameLocation() {
        var report = integrated(analyzer, mixedSource());

        assertThat(report.totalDefects()).isEqualTo(11);
        assertThat(report.duplicatesRemoved()).isZero();
        assertThat(run(report).status()).isEqualTo(EngineRun.Status.COMPLETED);
        assertThat(run(report).defectsFound()).isEqualTo(11);
        assertThat(report.defects()).allSatisfy(defect ->
                assertThat(defect.engine()).isEqualTo(DetectionEngine.PMD_CPD));
        assertThat(report.defects()).filteredOn(defect -> defect.lineNumber() == 3 && defect.columnNumber() == 17)
                .extracting(Defect::name)
                .containsExactlyInAnyOrder("Poor method naming convention", "Long method", "Missing documentation");
        assertThat(report.defects()).filteredOn(defect -> defect.lineNumber() == 7 && defect.columnNumber() == 17)
                .extracting(Defect::name)
                .containsExactlyInAnyOrder("Empty conditional branch", "Excessive nested conditional statements");
    }

    @Test
    void serviceAttributesCpdFindingsInAPartialReport() {
        var report = integrated(analyzer, repeated(THIRTY, 2) + BROKEN);

        assertThat(run(report).status()).isEqualTo(EngineRun.Status.PARTIAL);
        assertThat(run(report).defectsFound()).isEqualTo(1);
        assertThat(run(report).message()).isEqualTo(PMD_PARSE_FAILED);
        assertThat(report.defects()).extracting(Defect::name, Defect::engine)
                .containsExactly(tuple(DUPLICATE, DetectionEngine.PMD_CPD));
        assertThat(report.qualityScore().partialCoverage()).isTrue();
        assertThat(report.qualityScore().score()).isEqualTo(95);
    }

    @Test
    void serviceAttributesPmdFindingsInAPartialReport() {
        String source = "class Example { private int spare; }";
        var failingCpd = withStages(() -> analyzer.analyzePmd(FILE, source), () -> {
            throw new IllegalStateException("private CPD fixture detail");
        });

        var report = integrated(failingCpd, source);

        assertThat(run(report).status()).isEqualTo(EngineRun.Status.PARTIAL);
        assertThat(run(report).defectsFound()).isEqualTo(1);
        assertThat(run(report).message())
                .isEqualTo("Duplicate code checks could not be completed; PMD rule findings are included.");
        assertThat(report.defects()).extracting(Defect::name, Defect::engine)
                .containsExactly(tuple("Unused private field", DetectionEngine.PMD_CPD));
        assertThat(report.qualityScore().partialCoverage()).isTrue();
        assertThat(report.qualityScore().score()).isEqualTo(98);
    }

    @Test
    void serviceKeepsPartialStatusWithZeroFindingsAndMarksTheScoreAsPartial() throws IOException {
        var report = integrated(analyzer, BROKEN);

        assertThat(report.defects()).isEmpty();
        assertThat(run(report).status()).isEqualTo(EngineRun.Status.PARTIAL);
        assertThat(run(report).defectsFound()).isZero();
        assertThat(run(report).message()).isEqualTo(PMD_PARSE_FAILED);
        assertThat(report.qualityScore().partialCoverage()).isTrue();
        assertThat(report.qualityScore().score()).isEqualTo(100);

        try (var reader = new PdfReader(new ReportPdfService().render(report))) {
            String firstPage = new PdfTextExtractor(reader).getTextFromPage(1).replaceAll("\\s+", " ");
            assertThat(firstPage).contains("100/100", "Partial coverage:", "Partial", PMD_PARSE_FAILED);
        }
    }

    @Test
    void distinguishesSuccessfulEmptyReportsFromFailedReports() {
        var success = integrated(analyzer, "class Clean {}");
        assertThat(run(success).status()).isEqualTo(EngineRun.Status.COMPLETED);
        assertThat(success.defects()).isEmpty();
        assertThat(success.qualityScore().score()).isEqualTo(100);

        var failure = integrated(analyzer, "class Broken { String value = \"unterminated;\n}");
        assertThat(run(failure).status()).isEqualTo(EngineRun.Status.FAILED);
        assertThat(run(failure).message()).isEqualTo("PMD rules and duplicate code checks could not be completed.");
        assertThat(failure.defects()).isEmpty();
        assertThat(failure.qualityScore().score()).isNull();
    }

    @Test
    void serviceKeepsBothEmptyBranchesOnTheSameLine() {
        var report = integrated(analyzer, "class Example { void run(boolean flag) { if (flag) {} else {} } }");

        assertThat(report.defects()).extracting(Defect::name, Defect::lineNumber, Defect::columnNumber)
                .containsExactly(tuple("Empty conditional branch", 1, 42), tuple("Empty conditional branch", 1, 60));
        assertThat(report.duplicatesRemoved()).isZero();
    }

    @Test
    void serviceKeepsBothCpdGroupsAtDifferentColumnsOnTheSameLine() {
        var report = integrated(analyzer, independentGroups().replace('\n', ' '));

        assertThat(report.defects()).extracting(Defect::name, Defect::lineNumber, Defect::columnNumber)
                .containsExactly(tuple(DUPLICATE, 1, 66), tuple(DUPLICATE, 1, 275));
        assertThat(report.duplicatesRemoved()).isZero();
    }

    @Test
    void documentsTheSharedDeduplicatorDroppingOneOfTwoNativeCpdGroupsAtTheSameAnchor() {
        String source = repeated(THIRTY, 3)
                .replace("finish1();", "accept(8);\n        finish1();")
                .replace("finish3();", "accept(8);\n        finish3();");
        String shorter = description(30, 3, "4:9-10:28, 16:9-22:28, 27:9-33:28");
        String longer = description(34, 2, "4:9-11:18, 27:9-34:18");

        var findings = analyzer.analyzeWithStatus(FILE, source).defects();
        assertThat(findings).extracting(Defect::name, Defect::lineNumber, Defect::columnNumber, Defect::description)
                .containsExactly(tuple(DUPLICATE, 4, 9, shorter), tuple(DUPLICATE, 4, 9, longer));

        var report = integrated(analyzer, source);
        // Known shared defect. After the shared fix, both descriptions should survive and duplicatesRemoved should be zero.
        assertThat(run(report).defectsFound()).isEqualTo(2);
        assertThat(report.duplicatesRemoved()).isEqualTo(1);
        assertThat(report.defects()).extracting(Defect::description).containsExactly(shorter);
    }

    @Test
    void serviceRemovesGenuineDuplicatesWithTheSameOccurrenceRanges() {
        String source = repeated(THIRTY, 2);
        var original = analyzer.analyzeCpd(FILE, source).findings().getFirst();
        var sameFinding = analyzer.analyzeCpd(FILE, source).findings().getFirst();
        assertThat(original.id()).isNotEqualTo(sameFinding.id());
        var duplicateResults = withStages(List::of, () -> new PmdCpdOutcome.Stage(List.of(original, sameFinding), null));

        var report = integrated(duplicateResults, source);

        assertThat(run(report).defectsFound()).isEqualTo(2);
        assertThat(report.duplicatesRemoved()).isEqualTo(1);
        assertThat(report.defects()).containsExactly(original.withEngine(DetectionEngine.PMD_CPD));
    }

    private static AnalysisResponse integrated(PmdCpdAnalyzer analyzer, String source) {
        // Opt in only for this service instance. The production analyzer remains disabled.
        CodeAnalyzer enabledFixture = new CodeAnalyzer() {
            @Override
            public DetectionEngine engine() {
                return analyzer.engine();
            }

            @Override
            public boolean isImplemented() {
                return true;
            }

            @Override
            public EngineAnalysisResult analyzeWithStatus(String fileName, String sourceCode) {
                return analyzer.analyzeWithStatus(fileName, sourceCode);
            }
        };
        var service = new AnalysisService(List.of(enabledFixture));
        try {
            return service.analyze(new AnalysisRequest(FILE, source));
        } finally {
            service.destroy();
        }
    }

    private static EngineRun run(AnalysisResponse report) {
        return report.engineRuns().stream().filter(run -> run.id() == DetectionEngine.PMD_CPD)
                .findFirst().orElseThrow();
    }
}
