package com.codequality.checker.service.history;

import com.codequality.checker.dto.AnalysisComparison;
import com.codequality.checker.dto.AnalysisResponse;
import com.codequality.checker.dto.AnalysisStatus;
import com.codequality.checker.dto.AnalysisSummary;
import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.Severity;
import com.codequality.checker.service.dedup.LocationAndDescriptionKeyStrategy;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Compares two saved analyses.
 *
 * <p>Findings are matched by category, name and normalized description, not by line, because edits move code
 * between lines. Each finding in one analysis matches at most one finding in the other.
 */
@Service
public class AnalysisComparisonService {
    private final AnalysisHistoryService history;

    public AnalysisComparisonService(AnalysisHistoryService history) {
        this.history = history;
    }

    public AnalysisComparison compare(UUID baseId, UUID targetId) {
        AnalysisResponse base = history.get(baseId).report();
        AnalysisResponse target = history.get(targetId).report();
        return compare(history.summary(baseId), base, history.summary(targetId), target);
    }

    static AnalysisComparison compare(AnalysisSummary baseSummary, AnalysisResponse base,
                                      AnalysisSummary targetSummary, AnalysisResponse target) {
        var severityChanges = new EnumMap<Severity, Integer>(Severity.class);
        for (Severity severity : Severity.values()) {
            severityChanges.put(severity, target.severityCounts().getOrDefault(severity, 0)
                    - base.severityCounts().getOrDefault(severity, 0));
        }
        var categoryChanges = new EnumMap<DefectType, Integer>(DefectType.class);
        for (DefectType category : DefectType.values()) {
            categoryChanges.put(category, target.categoryCounts().getOrDefault(category, 0)
                    - base.categoryCounts().getOrDefault(category, 0));
        }

        Map<List<Object>, List<Defect>> unmatchedBase = new HashMap<>();
        for (Defect defect : base.defects()) {
            unmatchedBase.computeIfAbsent(matchKey(defect), key -> new ArrayList<>()).add(defect);
        }
        var newDefects = new ArrayList<Defect>();
        int unchanged = 0;
        for (Defect defect : target.defects()) {
            List<Defect> candidates = unmatchedBase.get(matchKey(defect));
            if (candidates == null || candidates.isEmpty()) {
                newDefects.add(defect);
            } else {
                candidates.removeFirst();
                unchanged++;
            }
        }
        var resolved = new ArrayList<Defect>();
        for (Defect defect : base.defects()) {
            List<Defect> remaining = unmatchedBase.get(matchKey(defect));
            if (remaining.remove(defect)) {
                resolved.add(defect);
            }
        }

        Integer scoreChange = base.quality().score() != null && target.quality().score() != null
                ? target.quality().score() - base.quality().score() : null;

        var notes = new ArrayList<String>();
        if (!base.fileName().equalsIgnoreCase(target.fileName())) {
            notes.add("The analyses are of different files (" + base.fileName() + " and " + target.fileName() + ").");
        }
        if (scoreChange == null) {
            notes.add("The score change is unavailable because at least one analysis was not scored.");
        }
        if (base.status() != AnalysisStatus.COMPLETE || target.status() != AnalysisStatus.COMPLETE) {
            notes.add("At least one analysis had incomplete engine coverage, so some differences may reflect "
                    + "engine availability rather than code changes.");
        }
        return new AnalysisComparison(baseSummary, targetSummary, scoreChange,
                target.totalDefects() - base.totalDefects(), severityChanges, categoryChanges,
                List.copyOf(newDefects), List.copyOf(resolved), unchanged, List.copyOf(notes));
    }

    private static List<Object> matchKey(Defect defect) {
        return List.of(defect.category(), LocationAndDescriptionKeyStrategy.normalize(defect.name()),
                LocationAndDescriptionKeyStrategy.normalize(defect.description()));
    }
}
