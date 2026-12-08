package com.codequality.checker.controller;

import com.codequality.checker.dto.AnalysisResponse;
import com.codequality.checker.service.report.PdfReportService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * PDF for Demo Mode. Demo reports exist only in the browser, so the client sends the report. The resulting
 * PDF is always labelled as a demo, so it cannot be mistaken for a report produced by the detection engines.
 */
@RestController
@RequestMapping("/api/reports")
public class ReportController {
    static final int MAX_DEMO_FINDINGS = 500;

    private final PdfReportService pdfReports;

    public ReportController(PdfReportService pdfReports) {
        this.pdfReports = pdfReports;
    }

    @PostMapping("/demo.pdf")
    public ResponseEntity<byte[]> demoPdf(@RequestBody AnalysisResponse report) {
        if (report.fileName() == null || report.fileName().isBlank() || report.fileName().length() > 255
                || report.defects() == null || report.defects().size() > MAX_DEMO_FINDINGS
                || report.defects().stream().anyMatch(defect -> defect == null || defect.severity() == null
                || defect.category() == null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Send a valid demo report.");
        }
        return PdfResponses.attachment(pdfReports.generate(report, true), "demo-" + report.fileName());
    }
}
