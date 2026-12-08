package com.codequality.checker.service.report;

import com.codequality.checker.dto.AnalysisMetrics;
import com.codequality.checker.dto.AnalysisResponse;
import com.codequality.checker.dto.AnalysisStatus;
import com.codequality.checker.dto.EngineRunResult;
import com.codequality.checker.analyzer.EngineAnalysisStatus;
import com.codequality.checker.dto.QualityScore;
import com.codequality.checker.dto.ScoreLine;
import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.DetectionEngine;
import com.codequality.checker.model.Severity;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import org.openpdf.text.Document;
import org.openpdf.text.DocumentException;
import org.openpdf.text.Element;
import org.openpdf.text.Font;
import org.openpdf.text.PageSize;
import org.openpdf.text.Paragraph;
import org.openpdf.text.Phrase;
import org.openpdf.text.Rectangle;
import org.openpdf.text.pdf.ColumnText;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;
import org.openpdf.text.pdf.PdfPageEventHelper;
import org.openpdf.text.pdf.PdfWriter;
import org.springframework.stereotype.Service;

/**
 * Renders an analysis report as a PDF document.
 *
 * <p>Sections: header, summary and quality score, severity and category counts, engine statuses, execution
 * metrics and detailed findings. Demo reports carry a "DEMO" label on every page.
 */
@Service
public class PdfReportService {
    static final String APPLICATION_NAME = "Automated Code Quality Checker";
    private static final DateTimeFormatter TIMESTAMP =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss z", Locale.ROOT);

    private static final Color INK = new Color(0x1F, 0x29, 0x37);
    private static final Color MUTED = new Color(0x5B, 0x67, 0x78);
    private static final Color ACCENT = new Color(0x28, 0x5F, 0xC8);
    private static final Color HEADER_FILL = new Color(0xE8, 0xEE, 0xF8);
    private static final Color RULE = new Color(0xC9, 0xD2, 0xE0);
    private static final Color HIGH = new Color(0xB4, 0x23, 0x18);
    private static final Color MEDIUM = new Color(0x9A, 0x5B, 0x00);
    private static final Color LOW = new Color(0x1F, 0x5F, 0xBF);
    private static final Color WARNING_FILL = new Color(0xFF, 0xF4, 0xDB);

    private static final Font TITLE = new Font(Font.HELVETICA, 18, Font.BOLD, INK);
    private static final Font HEADING = new Font(Font.HELVETICA, 12.5f, Font.BOLD, ACCENT);
    private static final Font BODY = new Font(Font.HELVETICA, 9.5f, Font.NORMAL, INK);
    private static final Font BODY_BOLD = new Font(Font.HELVETICA, 9.5f, Font.BOLD, INK);
    private static final Font SMALL = new Font(Font.HELVETICA, 8, Font.NORMAL, MUTED);
    private static final Font TABLE_HEADER = new Font(Font.HELVETICA, 8.5f, Font.BOLD, INK);
    private static final Font TABLE = new Font(Font.HELVETICA, 8.5f, Font.NORMAL, INK);
    private static final Font SCORE = new Font(Font.HELVETICA, 28, Font.BOLD, ACCENT);

    private final ZoneId zone;

    public PdfReportService() {
        this(ZoneId.systemDefault());
    }

    PdfReportService(ZoneId zone) {
        this.zone = zone;
    }

    /**
     * @param report the analysis to render
     * @param demo   true for illustrative Demo Mode reports, which are labelled on every page
     */
    public byte[] generate(AnalysisResponse report, boolean demo) {
        var output = new ByteArrayOutputStream();
        var document = new Document(PageSize.A4, 40, 40, 48, 48);
        try {
            PdfWriter writer = PdfWriter.getInstance(document, output);
            writer.setPageEvent(new Footer(demo));
            document.addTitle(APPLICATION_NAME + " - " + safe(report.fileName()));
            document.addCreator(APPLICATION_NAME);
            document.open();

            header(document, report, demo);
            summary(document, report);
            counts(document, report);
            engines(document, report.engineResults(), demo);
            metrics(document, report, demo);
            findings(document, report);
        } catch (DocumentException failure) {
            throw new IllegalStateException("The PDF report could not be generated", failure);
        } finally {
            if (document.isOpen()) {
                document.close();
            }
        }
        return output.toByteArray();
    }

    private void header(Document document, AnalysisResponse report, boolean demo) {
        document.add(new Paragraph(APPLICATION_NAME, TITLE));
        Paragraph subtitle = new Paragraph("Static analysis report" + (demo ? " - DEMO (illustrative findings only)" : ""),
                demo ? new Font(Font.HELVETICA, 10, Font.BOLD, MEDIUM) : SMALL);
        subtitle.setSpacingAfter(10);
        document.add(subtitle);

        PdfPTable table = table(new float[]{1.2f, 3.8f});
        labelRow(table, "File", safe(report.fileName()));
        labelRow(table, "Analyzed", formatInstant(report.analyzedAt()));
        if (report.analysisId() != null) {
            labelRow(table, "Analysis ID", report.analysisId().toString());
        }
        labelRow(table, "Coverage", statusText(report.status()));
        document.add(table);

        if (demo) {
            notice(document, "Demo Mode report: the findings are illustrative sample data. Detection engines were not run.");
        } else if (report.status() == AnalysisStatus.PARTIAL) {
            notice(document, "Partial analysis: not every detection engine contributed findings. "
                    + "Results may be incomplete. See Detection engines below.");
        } else if (report.status() == AnalysisStatus.NOT_ANALYZED) {
            notice(document, "No detection engine completed successfully. The defect status of this file is undetermined.");
        }
    }

    private void summary(Document document, AnalysisResponse report) {
        section(document, "Quality score");
        QualityScore quality = report.quality();
        if (quality == null) {
            document.add(new Paragraph("No score is available for this report.", BODY));
            return;
        }
        PdfPTable layout = new PdfPTable(new float[]{1.1f, 3.9f});
        layout.setWidthPercentage(100);
        PdfPCell scoreCell = new PdfPCell();
        scoreCell.setBorder(Rectangle.NO_BORDER);
        scoreCell.setVerticalAlignment(Element.ALIGN_MIDDLE);
        Paragraph score = new Paragraph(quality.score() == null ? "N/A" : quality.score() + "", SCORE);
        score.setAlignment(Element.ALIGN_CENTER);
        scoreCell.addElement(score);
        Paragraph outOf = new Paragraph(quality.score() == null ? "not scored" : "out of 100", SMALL);
        outOf.setAlignment(Element.ALIGN_CENTER);
        scoreCell.addElement(outOf);
        layout.addCell(scoreCell);

        PdfPCell explanation = new PdfPCell();
        explanation.setBorder(Rectangle.NO_BORDER);
        explanation.addElement(new Paragraph(safe(quality.basis()), BODY));
        explanation.addElement(new Paragraph("Formula: " + safe(quality.formula()), BODY_BOLD));
        explanation.addElement(new Paragraph(safe(quality.disclaimer()), SMALL));
        layout.addCell(explanation);
        document.add(layout);

        PdfPTable breakdown = table(new float[]{2, 1, 1, 1});
        headerRow(breakdown, "Severity", "Findings", "Weight", "Points");
        for (ScoreLine line : quality.breakdown()) {
            breakdown.addCell(cell(line.severity().name(), severityFont(line.severity())));
            breakdown.addCell(number(line.count()));
            breakdown.addCell(number(line.weight()));
            breakdown.addCell(number(line.points()));
        }
        breakdown.addCell(cell("Total penalty", TABLE_HEADER));
        breakdown.addCell(cell("", TABLE));
        breakdown.addCell(cell("", TABLE));
        breakdown.addCell(number(quality.penalty()));
        document.add(breakdown);
    }

    private void counts(Document document, AnalysisResponse report) {
        section(document, "Defect summary");
        boolean scored = report.status() != AnalysisStatus.NOT_ANALYZED;
        document.add(new Paragraph("Total defects: " + (scored ? report.totalDefects() : "undetermined"), BODY_BOLD));

        PdfPTable bySeverity = table(new float[]{1, 1, 1});
        headerRow(bySeverity, "High", "Medium", "Low");
        for (Severity severity : Severity.values()) {
            bySeverity.addCell(numberCell(count(report.severityCounts(), severity), severityFont(severity)));
        }
        document.add(bySeverity);

        PdfPTable byCategory = table(new float[]{1, 1, 1, 1});
        for (DefectType category : DefectType.values()) {
            headerRow(byCategory, categoryName(category));
        }
        for (DefectType category : DefectType.values()) {
            byCategory.addCell(number(count(report.categoryCounts(), category)));
        }
        document.add(byCategory);
    }

    private void engines(Document document, List<EngineRunResult> results, boolean demo) {
        section(document, "Detection engines");
        if (results == null || results.isEmpty()) {
            document.add(new Paragraph("No engine information is available for this report.", BODY));
            return;
        }
        PdfPTable table = table(new float[]{2.2f, 1.1f, 1.1f, 1, 1, 3.6f});
        headerRow(table, "Engine", "Owner", "Status", "Time (ms)", "Findings", "Details");
        for (EngineRunResult result : results) {
            table.addCell(cell(safe(result.name()), TABLE));
            table.addCell(cell(result.engine() == null ? "" : result.engine().owner(), TABLE));
            table.addCell(cell(result.status().name(), statusFont(result.status())));
            table.addCell(cell(demo || result.status() == EngineAnalysisStatus.SKIPPED ? "-"
                    : String.format(Locale.ROOT, "%.2f", result.durationMs()), TABLE, Element.ALIGN_RIGHT));
            table.addCell(number(result.findings()));
            table.addCell(cell(safe(result.message()), TABLE));
        }
        document.add(table);
    }

    private void metrics(Document document, AnalysisResponse report, boolean demo) {
        section(document, "Execution metrics");
        AnalysisMetrics metrics = report.metrics();
        PdfPTable table = table(new float[]{2.5f, 2.5f});
        String time = demo ? "Not measured in Demo Mode" : metrics == null ? report.executionTimeMs() + " ms"
                : String.format(Locale.ROOT, "%.2f ms", metrics.totalTimeMs());
        labelRow(table, "Total analysis time", time);
        if (metrics != null) {
            labelRow(table, "Findings returned by engines", metrics.rawFindings() + "");
            labelRow(table, "Duplicate findings merged", metrics.duplicatesRemoved() + "");
            labelRow(table, "Findings in this report", metrics.reportedFindings() + "");
            labelRow(table, "Engines: succeeded / partial / failed / skipped", metrics.succeededEngines() + " / "
                    + metrics.partialEngines() + " / " + metrics.failedEngines() + " / " + metrics.skippedEngines());
        }
        document.add(table);
    }

    private void findings(Document document, AnalysisResponse report) {
        section(document, "Detailed findings");
        List<Defect> defects = report.defects() == null ? List.of() : report.defects();
        if (defects.isEmpty()) {
            document.add(new Paragraph(report.status() == AnalysisStatus.NOT_ANALYZED
                    ? "No findings: no detection engine ran successfully, so this does not mean the file is defect-free."
                    : "No defects were reported by the detection engines that ran.", BODY));
            return;
        }
        PdfPTable table = table(new float[]{0.45f, 0.6f, 0.95f, 1.25f, 4.2f, 1.6f});
        table.setHeaderRows(1);
        headerRow(table, "#", "Line", "Severity", "Category", "Finding and suggested solution", "Engine(s)");
        int index = 1;
        for (Defect defect : defects) {
            table.addCell(number(index++));
            table.addCell(cell(defect.lineNumber() + (defect.columnNumber() == null ? "" : ":" + defect.columnNumber()),
                    TABLE, Element.ALIGN_RIGHT));
            table.addCell(cell(defect.severity().name(), severityFont(defect.severity())));
            table.addCell(cell(categoryName(defect.category()), TABLE));

            PdfPCell detail = baseCell();
            detail.addElement(new Paragraph(safe(defect.name()), TABLE_HEADER));
            detail.addElement(new Paragraph(safe(defect.description()), TABLE));
            Paragraph solution = new Paragraph("Suggested solution: " + safe(defect.suggestedSolution()), SMALL);
            solution.setSpacingBefore(2);
            detail.addElement(solution);
            table.addCell(detail);

            table.addCell(cell(engineNames(defect), TABLE));
        }
        document.add(table);
    }

    // ---- Building blocks -------------------------------------------------------------------------------

    private static void section(Document document, String title) {
        Paragraph heading = new Paragraph(title, HEADING);
        heading.setSpacingBefore(14);
        heading.setSpacingAfter(6);
        document.add(heading);
    }

    private static void notice(Document document, String text) {
        PdfPTable box = table(new float[]{1});
        PdfPCell cell = cell(text, BODY_BOLD);
        cell.setBackgroundColor(WARNING_FILL);
        cell.setBorderColor(new Color(0xE0, 0xB8, 0x5C));
        cell.setPadding(7);
        box.addCell(cell);
        box.setSpacingBefore(8);
        document.add(box);
    }

    private static PdfPTable table(float[] widths) {
        PdfPTable table = new PdfPTable(widths);
        table.setWidthPercentage(100);
        table.setSpacingBefore(4);
        table.setSpacingAfter(4);
        return table;
    }

    private static void headerRow(PdfPTable table, String... titles) {
        for (String title : titles) {
            PdfPCell cell = cell(title, TABLE_HEADER);
            cell.setBackgroundColor(HEADER_FILL);
            table.addCell(cell);
        }
    }

    private static void labelRow(PdfPTable table, String label, String value) {
        PdfPCell name = cell(label, TABLE_HEADER);
        name.setBackgroundColor(HEADER_FILL);
        table.addCell(name);
        table.addCell(cell(value, TABLE));
    }

    private static PdfPCell baseCell() {
        PdfPCell cell = new PdfPCell();
        cell.setPadding(5);
        cell.setBorderColor(RULE);
        cell.setBorderWidth(0.6f);
        return cell;
    }

    private static PdfPCell cell(String text, Font font) {
        return cell(text, font, Element.ALIGN_LEFT);
    }

    private static PdfPCell cell(String text, Font font, int alignment) {
        PdfPCell cell = new PdfPCell(new Phrase(text, font));
        cell.setPadding(5);
        cell.setBorderColor(RULE);
        cell.setBorderWidth(0.6f);
        cell.setHorizontalAlignment(alignment);
        return cell;
    }

    private static PdfPCell number(int value) {
        return numberCell(value, TABLE);
    }

    private static PdfPCell numberCell(int value, Font font) {
        return cell(Integer.toString(value), font, Element.ALIGN_RIGHT);
    }

    private static Font severityFont(Severity severity) {
        Color color = switch (severity) {
            case HIGH -> HIGH;
            case MEDIUM -> MEDIUM;
            case LOW -> LOW;
        };
        return new Font(Font.HELVETICA, 8.5f, Font.BOLD, color);
    }

    private static Font statusFont(EngineAnalysisStatus status) {
        Color color = switch (status) {
            case SUCCESS -> new Color(0x1B, 0x7A, 0x4B);
            case PARTIAL -> MEDIUM;
            case FAILED -> HIGH;
            case SKIPPED -> MUTED;
        };
        return new Font(Font.HELVETICA, 8.5f, Font.BOLD, color);
    }

    private static int count(Map<? extends Enum<?>, Integer> counts, Enum<?> key) {
        if (counts == null) return 0;
        Integer value = counts.get(key);
        return value == null ? 0 : value;
    }

    private static String statusText(AnalysisStatus status) {
        if (status == null) return "Unknown";
        return switch (status) {
            case COMPLETE -> "Complete - every detection engine ran successfully";
            case PARTIAL -> "Partial - at least one engine failed, was skipped or could not complete its analysis";
            case NOT_ANALYZED -> "Not analyzed - no detection engine completed successfully";
        };
    }

    private static String categoryName(DefectType category) {
        return switch (category) {
            case SYNTAX -> "Syntax";
            case VARIABLE_DATA -> "Variable & data";
            case LOGIC -> "Logic";
            case MAINTAINABILITY -> "Maintainability";
        };
    }

    private static String engineNames(Defect defect) {
        List<DetectionEngine> engines = defect.detectedBy().isEmpty() && defect.engine() != null
                ? List.of(defect.engine()) : defect.detectedBy();
        if (engines.isEmpty()) return "-";
        return engines.stream().map(DetectionEngine::displayName).collect(Collectors.joining(", "));
    }

    private String formatInstant(Instant instant) {
        return instant == null ? "Not recorded" : TIMESTAMP.format(instant.atZone(zone));
    }

    /**
     * The built-in PDF fonts cover the Windows-1252 character set only. Replace anything outside it, and
     * control characters, so that text is never silently dropped from the report.
     */
    static String safe(String text) {
        if (text == null) return "";
        CharsetEncoder encoder = Charset.forName("windows-1252").newEncoder();
        var result = new StringBuilder(text.length());
        text.codePoints().forEach(codePoint -> {
            if (codePoint == '\t') {
                result.append("    ");
            } else if (Character.isISOControl(codePoint) && codePoint != '\n') {
                result.append(' ');
            } else {
                String value = Character.toString(codePoint);
                result.append(encoder.canEncode(value) ? value : "?");
            }
        });
        return result.toString();
    }

    /** Page footer: application name, demo label and page number. */
    private static final class Footer extends PdfPageEventHelper {
        private final boolean demo;

        Footer(boolean demo) {
            this.demo = demo;
        }

        @Override
        public void onEndPage(PdfWriter writer, Document document) {
            float y = document.bottomMargin() - 22;
            String left = APPLICATION_NAME + (demo ? "  |  DEMO - illustrative findings" : "");
            ColumnText.showTextAligned(writer.getDirectContent(), Element.ALIGN_LEFT,
                    new Phrase(left, SMALL), document.left(), y, 0);
            ColumnText.showTextAligned(writer.getDirectContent(), Element.ALIGN_RIGHT,
                    new Phrase("Page " + writer.getPageNumber(), SMALL), document.right(), y, 0);
        }
    }
}
