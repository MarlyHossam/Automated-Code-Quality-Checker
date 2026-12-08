package com.codequality.checker.controller;

import com.codequality.checker.dto.AnalysisRequest;
import com.codequality.checker.dto.AnalysisResponse;
import com.codequality.checker.dto.EngineStatus;
import com.codequality.checker.service.AnalysisService;
import com.codequality.checker.service.history.AnalysisHistoryService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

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

    /** Analyzes the source and saves the report to the history. */
    @PostMapping("/analyze")
    public AnalysisResponse analyze(@Valid @RequestBody AnalysisRequest request) {
        return history.record(request, service.analyze(request));
    }
}
