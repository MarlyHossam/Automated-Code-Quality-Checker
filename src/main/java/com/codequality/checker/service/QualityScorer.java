package com.codequality.checker.service;

import com.codequality.checker.dto.QualityScore;
import com.codequality.checker.model.Severity;
import java.util.Map;

/**
 * Scores a report from 0 to 100: score = max(0, 100 - penalty), where each HIGH finding costs 10 points,
 * each MEDIUM finding 5 and each LOW finding 2. Grades: A from 90, B from 80, C from 70, D from 60, else F.
 */
public final class QualityScorer {
    public static final Map<Severity, Integer> WEIGHTS = Map.of(Severity.HIGH, 10, Severity.MEDIUM, 5, Severity.LOW, 2);

    private QualityScorer() {
    }

    /**
     * @param anyEngineCompleted true if any engine returned complete or partial results
     * @param partialCoverage    true if any engine did not complete all checks
     */
    public static QualityScore score(Map<Severity, Integer> severityCounts, boolean anyEngineCompleted,
                                     boolean partialCoverage) {
        int penalty = 0;
        for (Severity severity : Severity.values()) {
            penalty += WEIGHTS.get(severity) * severityCounts.getOrDefault(severity, 0);
        }
        if (!anyEngineCompleted) {
            return new QualityScore(null, null, penalty, partialCoverage);
        }
        int score = Math.max(0, 100 - penalty);
        return new QualityScore(score, partialCoverage ? null : grade(score), penalty, partialCoverage);
    }

    static String grade(int score) {
        if (score >= 90) return "A";
        if (score >= 80) return "B";
        if (score >= 70) return "C";
        if (score >= 60) return "D";
        return "F";
    }
}
