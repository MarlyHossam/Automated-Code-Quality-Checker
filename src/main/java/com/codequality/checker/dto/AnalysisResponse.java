package com.codequality.checker.dto;

import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.Severity;
import java.util.List;
import java.util.Map;

public record AnalysisResponse(String fileName, int totalDefects,
                               Map<Severity, Integer> severityCounts,
                               Map<DefectType, Integer> categoryCounts,
                               List<Defect> defects, long executionTimeMs,
                               List<EngineStatus> engines) {
}
