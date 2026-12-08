package com.codequality.checker.service.scoring;

import com.codequality.checker.dto.AnalysisStatus;
import com.codequality.checker.dto.EngineRunResult;
import com.codequality.checker.dto.QualityScore;
import com.codequality.checker.dto.ScoreLine;
import com.codequality.checker.model.Severity;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Calculates the quality score.
 *
 * <pre>
 * penalty = wHigh x HIGH + wMedium x MEDIUM + wLow x LOW     (counts after deduplication)
 * score   = max(0, 100 - penalty)
 * </pre>
 *
 * Default weights are 10, 4 and 1. No score is given when no engine produced findings, because an empty report
 * from engines that did not run says nothing about the source.
 */
@Component
public class QualityScoreCalculator {
    public static final int MAX_SCORE = 100;
    public static final String DISCLAIMER = "A relative indicator based only on the findings of this tool's "
            + "detection engines. It is not an absolute or universal measure of code quality.";

    private final ScoringProperties.Weights weights;

    public QualityScoreCalculator(ScoringProperties properties) {
        this.weights = properties.weights();
    }

    public QualityScore calculate(Map<Severity, Integer> severityCounts, AnalysisStatus status,
                                  List<EngineRunResult> engineResults) {
        var breakdown = new ArrayList<ScoreLine>();
        int penalty = 0;
        for (Severity severity : Severity.values()) {
            int count = severityCounts.getOrDefault(severity, 0);
            int weight = weights.of(severity);
            int points = Math.multiplyExact(count, weight);
            penalty = Math.addExact(penalty, points);
            breakdown.add(new ScoreLine(severity, count, weight, points));
        }

        long contributing = engineResults.stream().filter(EngineRunResult::contributed).count();
        String basis;
        Integer score;
        if (status == AnalysisStatus.NOT_ANALYZED) {
            score = null;
            basis = "Not scored: no detection engine completed successfully, so the defect status is undetermined.";
        } else {
            score = Math.max(0, MAX_SCORE - penalty);
            basis = status == AnalysisStatus.COMPLETE
                    ? "Based on findings from all " + engineResults.size() + " detection engines."
                    : "Provisional: based on findings from " + contributing + " of " + engineResults.size()
                    + " detection engines. Missing engines may hide further defects.";
        }
        return new QualityScore(score, penalty, formula(), List.copyOf(breakdown), basis, DISCLAIMER);
    }

    public String formula() {
        return "score = max(0, 100 - (" + weights.high() + " x HIGH + " + weights.medium() + " x MEDIUM + "
                + weights.low() + " x LOW))";
    }
}
