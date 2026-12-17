package com.codequality.checker.service;

import com.codequality.checker.dto.AnalysisResponse;
import com.codequality.checker.dto.EngineRun;
import com.codequality.checker.dto.QualityScore;
import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.DetectionEngine;
import com.codequality.checker.model.Severity;
import com.lowagie.text.Chunk;
import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Renders an analysis report as a printable A4 PDF. */
@Service
public class ReportPdfService {
    private static final DateTimeFormatter TIMESTAMP =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss z", Locale.ENGLISH).withZone(ZoneId.systemDefault());
    private static final Color HEADER_BACKGROUND = new Color(0x23, 0x3E, 0x68);
    private static final Color STRIPE = new Color(0xF2, 0xF5, 0xFA);
    private static final Map<Severity, Color> SEVERITY_COLORS = Map.of(
            Severity.HIGH, new Color(0xB4, 0x23, 0x18),
            Severity.MEDIUM, new Color(0x9A, 0x5B, 0x00),
            Severity.LOW, new Color(0x1F, 0x5F, 0xBF));

    /**
     * Liberation Sans, bundled with OpenPDF, embedded with Identity-H encoding so accented Latin, Greek, Cyrillic and
     * common symbols are kept. The standard Helvetica font only covers WinAnsi and drops everything else.
     */
    private static final String UNICODE_FONT = "font-fallback/LiberationSans-Regular.ttf";
    private static final BaseFont BASE_FONT = loadUnicodeFont();

    private final Font title = font(18, Font.BOLD, null);
    private final Font heading = font(13, Font.BOLD, null);
    private final Font body = font(9.5f, Font.NORMAL, null);
    private final Font bold = font(9.5f, Font.BOLD, null);
    private final Font muted = font(9, Font.NORMAL, new Color(0x55, 0x60, 0x70));
    private final Font tableHeader = font(9.5f, Font.BOLD, Color.WHITE);
    private final Font score = font(28, Font.BOLD, null);

    public byte[] render(AnalysisResponse report) {
        var output = new ByteArrayOutputStream();
        var document = new Document(PageSize.A4, 40, 40, 44, 44);
        try {
            PdfWriter.getInstance(document, output);
            document.addTitle("Code quality report: " + report.fileName());
            document.addCreator("Automated Code Quality Checker");
            document.open();
            addSummary(document, report);
            addEngineRuns(document, report);
            addDefects(document, report);
        } catch (DocumentException exception) {
            throw new IllegalStateException("Could not build the PDF report", exception);
        } finally {
            if (document.isOpen()) {
                document.close();
            }
        }
        return output.toByteArray();
    }

    private void addSummary(Document document, AnalysisResponse report) {
        document.add(new Paragraph("Code Quality Report", title));
        var meta = new Paragraph(report.fileName() + "  ·  " + TIMESTAMP.format(report.analyzedAt())
                + "  ·  " + report.lineCount() + " lines  ·  " + report.executionTimeMs() + " ms", muted);
        meta.setSpacingAfter(14);
        document.add(meta);

        QualityScore quality = report.qualityScore();
        var scoreLine = new Paragraph();
        if (quality.score() == null) {
            scoreLine.add(new Chunk("Quality score unavailable", heading));
            scoreLine.add(new Chunk("   No usable results were returned.", muted));
        } else {
            scoreLine.add(new Chunk(quality.score() + "/100  ", score));
            scoreLine.add(new Chunk(quality.partialCoverage() ? "Provisional" : "Grade " + quality.grade(), heading));
            scoreLine.add(new Chunk("   Penalty " + quality.penalty() + " (HIGH 10, MEDIUM 5, LOW 2 per finding)", muted));
        }
        document.add(scoreLine);
        if (quality.score() == null) return;
        if (quality.partialCoverage()) {
            document.add(new Paragraph("Partial coverage: some checks could not run. Additional defects may exist. "
                    + "A letter grade requires complete coverage.", muted));
        }

        var counts = table(new float[]{1, 1, 1, 1, 1});
        counts.setSpacingBefore(12);
        for (String label : new String[]{"Total findings", "High", "Medium", "Low", "Duplicates removed"}) {
            counts.addCell(headerCell(label));
        }
        counts.addCell(cell(String.valueOf(report.totalDefects()), bold));
        for (Severity severity : Severity.values()) {
            counts.addCell(cell(String.valueOf(report.severityCounts().getOrDefault(severity, 0)),
                    font(9.5f, Font.BOLD, SEVERITY_COLORS.get(severity))));
        }
        counts.addCell(cell(String.valueOf(report.duplicatesRemoved()), body));
        document.add(counts);

        var categories = table(new float[]{1, 1, 1, 1});
        categories.setSpacingBefore(8);
        for (DefectType category : DefectType.values()) {
            categories.addCell(headerCell(categoryName(category)));
        }
        for (DefectType category : DefectType.values()) {
            categories.addCell(cell(String.valueOf(report.categoryCounts().getOrDefault(category, 0)), body));
        }
        document.add(categories);
    }

    private void addEngineRuns(Document document, AnalysisResponse report) {
        document.add(sectionHeading("Engine execution"));
        var runs = table(new float[]{3, 1.6f, 1.2f, 1.2f, 4});
        for (String label : new String[]{"Engine", "Status", "Time", "Findings", "Notes"}) {
            runs.addCell(headerCell(label));
        }
        for (EngineRun run : report.engineRuns()) {
            runs.addCell(cell(run.name(), body));
            boolean problem = run.status() == EngineRun.Status.FAILED || run.status() == EngineRun.Status.TIMED_OUT
                    || run.status() == EngineRun.Status.PARTIAL;
            boolean ran = run.status() == EngineRun.Status.COMPLETED || run.status() == EngineRun.Status.PARTIAL;
            runs.addCell(cell(statusName(run.status()), problem ? bold : body));
            runs.addCell(cell(run.status() == EngineRun.Status.SKIPPED ? "—" : run.durationMs() + " ms", body));
            runs.addCell(cell(ran ? String.valueOf(run.defectsFound()) : "—", body));
            runs.addCell(cell(run.message() == null ? "" : run.message(), muted));
        }
        document.add(runs);
    }

    private void addDefects(Document document, AnalysisResponse report) {
        document.add(sectionHeading("Findings"));
        if (report.defects().isEmpty()) {
            QualityScore quality = report.qualityScore();
            String message = quality.score() == null ? "Code quality could not be assessed."
                    : quality.partialCoverage() ? "The completed checks found no defects. Other checks were unavailable."
                    : "No defects were detected.";
            document.add(new Paragraph(message, body));
            return;
        }
        var defects = table(new float[]{0.9f, 1.3f, 1.6f, 1.8f, 6});
        defects.setHeaderRows(1);
        for (String label : new String[]{"Line", "Severity", "Category", "Engine", "Finding"}) {
            defects.addCell(headerCell(label));
        }
        int row = 0;
        for (Defect defect : report.defects()) {
            Color background = row++ % 2 == 1 ? STRIPE : null;
            String position = defect.lineNumber() + (defect.columnNumber() == null ? "" : ":" + defect.columnNumber());
            defects.addCell(shaded(cell(position, body), background));
            defects.addCell(shaded(cell(defect.severity().name(),
                    font(9.5f, Font.BOLD, SEVERITY_COLORS.get(defect.severity()))),
                    background));
            defects.addCell(shaded(cell(categoryName(defect.category()), body), background));
            defects.addCell(shaded(cell(engineName(defect.engine()), body), background));
            var detail = new Phrase();
            detail.add(new Chunk(nullToEmpty(defect.name()) + "\n", bold));
            detail.add(new Chunk(nullToEmpty(defect.description()) + "\n", body));
            detail.add(new Chunk("Suggested solution: " + nullToEmpty(defect.suggestedSolution()), muted));
            defects.addCell(shaded(new PdfPCell(detail), background));
        }
        document.add(defects);
    }

    private static Font font(float size, int style, Color color) {
        return new Font(BASE_FONT, size, style, color);
    }

    private static BaseFont loadUnicodeFont() {
        try (InputStream stream = BaseFont.class.getClassLoader().getResourceAsStream(UNICODE_FONT)) {
            if (stream == null) {
                throw new IllegalStateException("The PDF font " + UNICODE_FONT + " is missing from the classpath");
            }
            return BaseFont.createFont(UNICODE_FONT, BaseFont.IDENTITY_H, BaseFont.EMBEDDED, true,
                    stream.readAllBytes(), null);
        } catch (IOException | DocumentException exception) {
            throw new IllegalStateException("Could not load the PDF font " + UNICODE_FONT, exception);
        }
    }

    private Paragraph sectionHeading(String text) {
        var paragraph = new Paragraph(text, heading);
        paragraph.setSpacingBefore(18);
        paragraph.setSpacingAfter(6);
        return paragraph;
    }

    private static PdfPTable table(float[] widths) {
        var table = new PdfPTable(widths);
        table.setWidthPercentage(100);
        return table;
    }

    private PdfPCell headerCell(String text) {
        var cell = new PdfPCell(new Phrase(text, tableHeader));
        cell.setBackgroundColor(HEADER_BACKGROUND);
        cell.setPadding(5);
        cell.setBorderColor(HEADER_BACKGROUND);
        return cell;
    }

    private static PdfPCell cell(String text, Font font) {
        var cell = new PdfPCell(new Phrase(text, font));
        cell.setPadding(5);
        cell.setVerticalAlignment(Element.ALIGN_TOP);
        cell.setBorderColor(new Color(0xD5, 0xDC, 0xE6));
        return cell;
    }

    private static PdfPCell shaded(PdfPCell cell, Color background) {
        cell.setPadding(5);
        cell.setBorderColor(new Color(0xD5, 0xDC, 0xE6));
        if (background != null) {
            cell.setBackgroundColor(background);
        }
        return cell;
    }

    private static String categoryName(DefectType category) {
        return switch (category) {
            case SYNTAX -> "Syntax";
            case VARIABLE_DATA -> "Variable & data";
            case LOGIC -> "Logic";
            case MAINTAINABILITY -> "Maintainability";
        };
    }

    private static String statusName(EngineRun.Status status) {
        return switch (status) {
            case COMPLETED -> "Completed";
            case PARTIAL -> "Partial";
            case FAILED -> "Failed";
            case TIMED_OUT -> "Timed out";
            case SKIPPED -> "Not implemented";
        };
    }

    private static String engineName(DetectionEngine engine) {
        return engine == null ? "" : engine.displayName();
    }

    private static String nullToEmpty(String text) {
        return text == null ? "" : text;
    }
}
