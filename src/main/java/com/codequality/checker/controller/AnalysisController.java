package com.codequality.checker.controller;

import com.codequality.checker.dto.AnalysisRequest;
import com.codequality.checker.dto.AnalysisResponse;
import com.codequality.checker.dto.EngineStatus;
import com.codequality.checker.service.AnalysisHistoryService;
import com.codequality.checker.service.AnalysisService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class AnalysisController {
    private final AnalysisService service;
    private final AnalysisHistoryService history;

    public AnalysisController(AnalysisService service, AnalysisHistoryService history) {
        this.service = service;
        this.history = history;
    }

    @GetMapping("/engines")
    public List<EngineStatus> engines() {
        return service.engineStatuses();
    }

    @PostMapping("/analyze")
    public AnalysisResponse analyze(@Valid @RequestBody AnalysisRequest request) {
        AnalysisResponse report = service.analyze(request);
        history.save(report, request.sourceCode());
        return report;
    }
}
