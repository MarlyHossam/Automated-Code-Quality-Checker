package com.codequality.checker.dto;

import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.Severity;
import java.util.List;
import java.util.Map;

/**
 * Differences from a base analysis to a target analysis. Changes are target minus base.
 * Findings match when engine, category, name and description are equal, so moved lines still match.
 *
 * @param scoreChange null when either analysis has no score
 */
public record AnalysisComparison(HistorySummary base, HistorySummary target, Integer scoreChange,
                                 int totalDefectsChange, Map<Severity, Integer> severityChanges,
                                 Map<DefectType, Integer> categoryChanges, List<Defect> newDefects,
                                 List<Defect> resolvedDefects, int unchangedDefects) {
}
