package com.codequality.checker.integration;

import com.codequality.checker.dto.AnalysisResponse;
import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.Severity;
import com.codequality.checker.service.report.PdfReportService;
import java.io.IOException;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;

import static com.codequality.checker.integration.TestDefects.defect;
import static com.codequality.checker.integration.TestReports.fixedEngine;
import static com.codequality.checker.integration.TestReports.report;
import static com.codequality.checker.model.DetectionEngine.CUSTOM_LOGIC;
import static com.codequality.checker.model.DetectionEngine.JAVA_COMPILER;
import static com.codequality.checker.model.DetectionEngine.PMD_CPD;
import static org.assertj.core.api.Assertions.assertThat;

class PdfReportServiceTests {
    private final PdfReportService service = new PdfReportService();

    @Test
    void containsHeaderScoreEnginesMetricsAndFindings() throws IOException {
        AnalysisResponse report = report("OrderTotal.java",
                fixedEngine(JAVA_COMPILER, defect("Missing semicolon", DefectType.SYNTAX, Severity.HIGH, 1,
                        "The return statement is missing its semicolon.")),
                fixedEngine(CUSTOM_LOGIC, defect("Negative quantity accepted", DefectType.LOGIC, Severity.MEDIUM, 2,
                        "A negative quantity produces a negative total.")))
                .withAnalysisId(UUID.fromString("00000000-0000-0000-0000-000000000042"));

        byte[] pdf = service.generate(report, false);
        String text = text(pdf);

        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
        assertThat(text).contains("Automated Code Quality Checker", "OrderTotal.java",
                "00000000-0000-0000-0000-000000000042", "Quality score", "86", "Formula",
                "Defect summary", "Total defects: 2", "Detection engines", "Java Compiler Engine",
                "Custom Logic Engine", "PMD & CPD Engine", "SKIPPED", "Execution metrics",
                "Duplicate findings merged", "Missing semicolon", "Negative quantity accepted",
                "Suggested solution", "Partial analysis", "Page 1");
        assertThat(text).doesNotContain("DEMO");
    }

    @Test
    void explainsAnEmptyReportFromEnginesThatRan() throws IOException {
        AnalysisResponse report = report("Clean.java", fixedEngine(JAVA_COMPILER), fixedEngine(CUSTOM_LOGIC),
                fixedEngine(PMD_CPD));

        String text = text(service.generate(report, false));

        assertThat(text).contains("No defects were reported", "100", "Complete");
    }

    @Test
    void doesNotPresentAnUnanalyzedFileAsDefectFree() throws IOException {
        String text = text(service.generate(report("Main.java"), false));

        assertThat(text).contains("N/A", "not scored", "undetermined",
                "this does not mean the file is defect-free");
    }

    @Test
    void labelsDemoReportsOnEveryPage() throws IOException {
        Defect[] many = IntStream.rangeClosed(1, 80).mapToObj(i -> defect("Finding " + i, DefectType.LOGIC,
                Severity.LOW, 1, "Description number " + i + " for a long report.")).toArray(Defect[]::new);
        byte[] pdf = service.generate(report("Demo.java", fixedEngine(CUSTOM_LOGIC, many)), true);

        try (var reader = new PdfReader(pdf)) {
            assertThat(reader.getNumberOfPages()).isGreaterThan(1);
            var extractor = new PdfTextExtractor(reader);
            for (int page = 1; page <= reader.getNumberOfPages(); page++) {
                assertThat(extractor.getTextFromPage(page)).contains("DEMO");
            }
        }
    }

    @Test
    void replacesCharactersTheBuiltInFontCannotShow() throws IOException {
        AnalysisResponse report = report("Main.java", fixedEngine(CUSTOM_LOGIC,
                defect("Unicode 中文 name", DefectType.LOGIC, Severity.LOW, 1, "Café 😀 text")));

        String text = text(service.generate(report, false));

        assertThat(text).contains("Unicode ?? name", "Café ? text");
    }

    private static String text(byte[] pdf) throws IOException {
        try (var reader = new PdfReader(pdf)) {
            var extractor = new PdfTextExtractor(reader);
            var text = new StringBuilder();
            for (int page = 1; page <= reader.getNumberOfPages(); page++) {
                text.append(extractor.getTextFromPage(page)).append('\n');
            }
            return text.toString();
        }
    }
}
