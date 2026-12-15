package com.codequality.checker;

import com.codequality.checker.analyzer.CodeAnalyzer;
import com.codequality.checker.dto.AnalysisRequest;
import com.codequality.checker.dto.AnalysisResponse;
import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.DetectionEngine;
import com.codequality.checker.model.Severity;
import com.codequality.checker.service.AnalysisService;
import com.codequality.checker.service.ReportPdfService;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A3: supported Unicode text must survive PDF generation. Supported means the characters covered by the PDF font,
 * Liberation Sans: accented Latin, Greek, Cyrillic and common typographic symbols. Arabic, CJK and emoji are not
 * covered by that font and are out of scope.
 */
class PdfUnicodeTests {
    private static final String ACCENTED = "Größe café naïve Ångström façade Łódź Šťastný";
    private static final String GREEK = "Ελληνικά γράμματα";
    private static final String CYRILLIC = "Русский текст";
    private static final String SYMBOLS = "€ £ ™ © ± “quoted” – —";

    @Test
    void keepsSupportedUnicodeInFindingsAndFileName() throws IOException {
        String text = extract(render("Prüfung_Ελλάδα_Тест.java", List.of(
                defect("Variable “größe” is unused", ACCENTED + " · " + GREEK, CYRILLIC + " " + SYMBOLS))));

        assertThat(text).contains("Prüfung_Ελλάδα_Тест.java");
        assertThat(text).contains("Variable “größe” is unused");
        assertThat(text).contains(ACCENTED, GREEK, CYRILLIC, SYMBOLS);
    }

    @Test
    void stillRendersPlainAsciiReports() throws IOException {
        String text = extract(render("Main.java", List.of(defect("Division by zero", "Uses a zero divisor.", "Fix it."))));

        assertThat(text).contains("Code Quality Report", "Main.java", "Division by zero", "Uses a zero divisor.");
    }

    private static byte[] render(String fileName, List<Defect> defects) {
        CodeAnalyzer engine = new CodeAnalyzer() {
            @Override
            public DetectionEngine engine() {
                return DetectionEngine.CUSTOM_LOGIC;
            }

            @Override
            public boolean isImplemented() {
                return true;
            }

            @Override
            public List<Defect> analyze(String name, String sourceCode) {
                return defects;
            }
        };
        var service = new AnalysisService(List.of(engine));
        try {
            AnalysisResponse report = service.analyze(new AnalysisRequest(fileName, "class Main {}"));
            return new ReportPdfService().render(report);
        } finally {
            service.destroy();
        }
    }

    private static String extract(byte[] pdf) throws IOException {
        var reader = new PdfReader(pdf);
        try {
            var extractor = new PdfTextExtractor(reader);
            var text = new StringBuilder();
            for (int page = 1; page <= reader.getNumberOfPages(); page++) {
                text.append(extractor.getTextFromPage(page)).append('\n');
            }
            // Table cells wrap long text onto several lines; compare words, not line layout.
            return text.toString().replaceAll("\\s+", " ");
        } finally {
            reader.close();
        }
    }

    private static Defect defect(String name, String description, String solution) {
        return new Defect(UUID.randomUUID(), name, DefectType.LOGIC, Severity.HIGH, "Main.java", 1, 1,
                description, solution);
    }
}
