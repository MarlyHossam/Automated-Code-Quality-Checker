package com.codequality.checker.controller;

import com.codequality.checker.dto.AnalysisComparison;
import com.codequality.checker.dto.AnalysisResponse;
import com.codequality.checker.dto.HistoryEntry;
import com.codequality.checker.dto.HistorySummary;
import com.codequality.checker.service.AnalysisHistoryService;
import com.codequality.checker.service.ReportPdfService;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/history")
public class HistoryController {
    private final AnalysisHistoryService history;
    private final ReportPdfService pdf;

    public HistoryController(AnalysisHistoryService history, ReportPdfService pdf) {
        this.history = history;
        this.pdf = pdf;
    }

    /** Saved analyses, newest first. */
    @GetMapping
    public List<HistorySummary> list() {
        return history.list();
    }

    @GetMapping("/{id}")
    public HistoryEntry find(@PathVariable UUID id) {
        return history.find(id);
    }

    @DeleteMapping
    public ResponseEntity<Void> clear() {
        history.clear();
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/compare")
    public AnalysisComparison compare(@RequestParam UUID baseId, @RequestParam UUID targetId) {
        return history.compare(baseId, targetId);
    }

    @GetMapping(value = "/{id}/report.pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> pdfReport(@PathVariable UUID id) {
        AnalysisResponse report = history.find(id).report();
        String fileName = report.fileName().replaceFirst("(?i)\\.java$", "") + "-report.pdf";
        var disposition = StandardCharsets.US_ASCII.newEncoder().canEncode(fileName)
                ? ContentDisposition.attachment().filename(fileName)
                : ContentDisposition.attachment().filename(fileName, StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.build().toString())
                .body(pdf.render(report));
    }
}
