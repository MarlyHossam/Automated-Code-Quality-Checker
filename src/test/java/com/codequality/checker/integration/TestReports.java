package com.codequality.checker.integration;

import com.codequality.checker.analyzer.CodeAnalyzer;
import com.codequality.checker.dto.AnalysisRequest;
import com.codequality.checker.dto.AnalysisResponse;
import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DetectionEngine;
import com.codequality.checker.service.AnalysisService;
import java.util.List;

/** Produces real reports through {@link AnalysisService} with fixed engine output. */
final class TestReports {
    private TestReports() {
    }

    static CodeAnalyzer fixedEngine(DetectionEngine engine, Defect... findings) {
        return new CodeAnalyzer() {
            @Override
            public DetectionEngine engine() {
                return engine;
            }

            @Override
            public boolean isImplemented() {
                return true;
            }

            @Override
            public List<Defect> analyze(String fileName, String sourceCode) {
                return List.of(findings);
            }
        };
    }

    static AnalysisResponse report(String fileName, CodeAnalyzer... engines) {
        return new AnalysisService(List.of(engines))
                .analyze(new AnalysisRequest(fileName, "class Main {\n}\n"));
    }
}
