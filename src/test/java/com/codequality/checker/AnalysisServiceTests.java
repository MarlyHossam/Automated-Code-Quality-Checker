package com.codequality.checker;

import com.codequality.checker.analyzer.CodeAnalyzer;
import com.codequality.checker.dto.AnalysisRequest;
import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.DetectionEngine;
import com.codequality.checker.model.Severity;
import com.codequality.checker.service.AnalysisService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AnalysisServiceTests {
    @Test
    void attributesMultipleCategoriesToOneEngineAndSkipsPendingEngines() {
        var implemented = new CodeAnalyzer() {
            @Override
            public DetectionEngine engine() {
                return DetectionEngine.CUSTOM_LOGIC;
            }

            @Override
            public boolean isImplemented() {
                return true;
            }

            @Override
            public List<Defect> analyze(String fileName, String sourceCode) {
                assertThat(sourceCode).isEqualTo("class Main {}");
                return List.of(
                        new Defect(UUID.randomUUID(), "Logic example", DefectType.LOGIC, Severity.HIGH,
                                fileName, 2, null, "Example", "Example fix"),
                        new Defect(UUID.randomUUID(), "Data example", DefectType.VARIABLE_DATA, Severity.LOW,
                                fileName, 1, 1, "Example", "Example fix"));
            }
        };
        var pending = new CodeAnalyzer() {
            @Override
            public DetectionEngine engine() {
                return DetectionEngine.JAVA_COMPILER;
            }

            @Override
            public List<Defect> analyze(String fileName, String sourceCode) {
                throw new AssertionError("A pending engine should never run");
            }
        };

        var service = new AnalysisService(List.of(implemented, pending));
        var report = service.analyze(new AnalysisRequest("Main.java", "class Main {}"));

        assertThat(report.totalDefects()).isEqualTo(2);
        assertThat(report.defects()).extracting(Defect::category)
                .containsExactly(DefectType.VARIABLE_DATA, DefectType.LOGIC);
        assertThat(report.defects()).extracting(Defect::engine).containsOnly(DetectionEngine.CUSTOM_LOGIC);
        assertThat(report.categoryCounts()).containsEntry(DefectType.VARIABLE_DATA, 1)
                .containsEntry(DefectType.LOGIC, 1).containsEntry(DefectType.SYNTAX, 0);
        assertThat(report.severityCounts()).containsEntry(Severity.HIGH, 1).containsEntry(Severity.LOW, 1);
    }
}
