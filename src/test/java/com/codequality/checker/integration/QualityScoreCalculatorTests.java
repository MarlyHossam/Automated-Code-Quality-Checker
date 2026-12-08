package com.codequality.checker.integration;

import com.codequality.checker.dto.AnalysisStatus;
import com.codequality.checker.dto.EngineRunResult;
import com.codequality.checker.analyzer.EngineAnalysisStatus;
import com.codequality.checker.dto.QualityScore;
import com.codequality.checker.dto.ScoreLine;
import com.codequality.checker.model.DetectionEngine;
import com.codequality.checker.model.Severity;
import com.codequality.checker.service.scoring.QualityScoreCalculator;
import com.codequality.checker.service.scoring.ScoringProperties;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class QualityScoreCalculatorTests {
    private final QualityScoreCalculator calculator = new QualityScoreCalculator(ScoringProperties.defaults());

    @Test
    void cleanCompleteAnalysisScores100() {
        QualityScore score = calculator.calculate(counts(0, 0, 0), AnalysisStatus.COMPLETE, results(3, 0));
        assertThat(score.score()).isEqualTo(100);
        assertThat(score.penalty()).isZero();
        assertThat(score.basis()).contains("all 3");
    }

    @Test
    void subtractsWeightedSeverityPointsAndExplainsEachRow() {
        QualityScore score = calculator.calculate(counts(2, 3, 5), AnalysisStatus.COMPLETE, results(3, 0));

        // 2 x 10 + 3 x 4 + 5 x 1 = 37
        assertThat(score.penalty()).isEqualTo(37);
        assertThat(score.score()).isEqualTo(63);
        assertThat(score.breakdown()).containsExactly(
                new ScoreLine(Severity.HIGH, 2, 10, 20),
                new ScoreLine(Severity.MEDIUM, 3, 4, 12),
                new ScoreLine(Severity.LOW, 5, 1, 5));
        assertThat(score.formula()).isEqualTo("score = max(0, 100 - (10 x HIGH + 4 x MEDIUM + 1 x LOW))");
        assertThat(score.disclaimer()).contains("not an absolute");
    }

    @Test
    void neverGoesBelowZero() {
        QualityScore score = calculator.calculate(counts(15, 0, 0), AnalysisStatus.COMPLETE, results(3, 0));
        assertThat(score.penalty()).isEqualTo(150);
        assertThat(score.score()).isZero();
    }

    @Test
    void givesNoScoreWhenNoEngineRan() {
        QualityScore score = calculator.calculate(counts(0, 0, 0), AnalysisStatus.NOT_ANALYZED, results(0, 3));
        assertThat(score.score()).isNull();
        assertThat(score.basis()).startsWith("Not scored");
    }

    @Test
    void marksPartialScoresAsProvisional() {
        QualityScore score = calculator.calculate(counts(0, 1, 0), AnalysisStatus.PARTIAL, results(2, 1));
        assertThat(score.score()).isEqualTo(96);
        assertThat(score.basis()).startsWith("Provisional").contains("2 of 3");
    }

    @Test
    void usesConfiguredWeights() {
        var custom = new QualityScoreCalculator(new ScoringProperties(new ScoringProperties.Weights(20, 5, 0)));
        QualityScore score = custom.calculate(counts(1, 2, 50), AnalysisStatus.COMPLETE, results(3, 0));
        assertThat(score.score()).isEqualTo(70);
        assertThat(score.formula()).contains("20 x HIGH", "5 x MEDIUM", "0 x LOW");
    }

    private static Map<Severity, Integer> counts(int high, int medium, int low) {
        return Map.of(Severity.HIGH, high, Severity.MEDIUM, medium, Severity.LOW, low);
    }

    private static List<EngineRunResult> results(int succeeded, int skipped) {
        var engines = Arrays.asList(DetectionEngine.values());
        return engines.stream().limit(succeeded + skipped).map(engine -> new EngineRunResult(engine,
                engine.displayName(), engines.indexOf(engine) < succeeded ? EngineAnalysisStatus.SUCCESS
                : EngineAnalysisStatus.SKIPPED, 0, 0, "")).toList();
    }
}
