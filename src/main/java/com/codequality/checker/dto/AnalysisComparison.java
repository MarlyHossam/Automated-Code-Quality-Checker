package com.codequality.checker.dto;

import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.Severity;
import java.util.List;
import java.util.Map;

/**
 * Differences from a base analysis to a target analysis. Positive changes mean the target has more.
 *
 * @param scoreChange     target score minus base score, or {@code null} if either was not scored
 * @param newDefects      findings in the target with no matching finding in the base
 * @param resolvedDefects findings in the base with no matching finding in the target
 * @param notes           caveats, such as different files or different engine coverage
 */
public record AnalysisComparison(AnalysisSummary base, AnalysisSummary target, Integer scoreChange,
                                 int totalDefectChange, Map<Severity, Integer> severityChanges,
                                 Map<DefectType, Integer> categoryChanges, List<Defect> newDefects,
                                 List<Defect> resolvedDefects, int unchangedDefects, List<String> notes) {
}
