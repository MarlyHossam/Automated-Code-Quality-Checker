package com.codequality.checker.controller;

import com.codequality.checker.dto.AnalysisComparison;
import com.codequality.checker.dto.AnalysisSummary;
import com.codequality.checker.dto.StoredAnalysis;
import com.codequality.checker.service.history.AnalysisComparisonService;
import com.codequality.checker.service.history.AnalysisHistoryService;
import com.codequality.checker.service.report.PdfReportService;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/analyses")
public class HistoryController {
    private final AnalysisHistoryService history;
    private final AnalysisComparisonService comparisons;
    private final PdfReportService pdfReports;

    public HistoryController(AnalysisHistoryService history, AnalysisComparisonService comparisons,
                             PdfReportService pdfReports) {
        this.history = history;
        this.comparisons = comparisons;
        this.pdfReports = pdfReports;
    }

    @GetMapping
    public List<AnalysisSummary> list() {
        return history.list();
    }

    @GetMapping("/{id}")
    public StoredAnalysis get(@PathVariable UUID id) {
        return history.get(id);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        history.delete(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/compare")
    public AnalysisComparison compare(@RequestParam UUID baseId, @RequestParam UUID targetId) {
        return comparisons.compare(baseId, targetId);
    }

    @GetMapping("/{id}/report.pdf")
    public ResponseEntity<byte[]> pdf(@PathVariable UUID id) {
        var report = history.get(id).report();
        return PdfResponses.attachment(pdfReports.generate(report, false), report.fileName());
    }
}
