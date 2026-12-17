package com.codequality.checker;

import com.codequality.checker.dto.AnalysisResponse;
import com.codequality.checker.dto.QualityScore;
import com.codequality.checker.model.Severity;
import com.codequality.checker.service.AnalysisHistoryService;
import com.codequality.checker.service.QualityScorer;
import com.codequality.checker.service.ReportPdfService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class QualityCoverageTests {
    @ParameterizedTest
    @CsvSource({"0,0,0,100,A", "1,0,0,90,A", "0,1,3,89,B", "2,0,0,80,B", "1,1,3,79,C",
            "3,0,0,70,C", "2,1,3,69,D", "4,0,0,60,D", "3,1,3,59,F", "11,0,0,0,F"})
    void onlyCompleteScoresReceiveGrades(int high, int medium, int low, int score, String grade) {
        var counts = Map.of(Severity.HIGH, high, Severity.MEDIUM, medium, Severity.LOW, low);
        int penalty = high * 10 + medium * 5 + low * 2;
        assertThat(QualityScorer.score(counts, true, false)).isEqualTo(new QualityScore(score, grade, penalty, false));
        assertThat(QualityScorer.score(counts, true, true)).isEqualTo(new QualityScore(score, null, penalty, true));
    }

    private AnalysisResponse report(QualityScore quality) {
        return new AnalysisResponse(UUID.randomUUID(), Instant.now(), "Main.java", 1, 0, Map.of(), Map.of(),
                List.of(), 0, quality, 1, List.of(), List.of());
    }

    @Test
    void comparesOnlyCompletePairsInBothDirections() {
        var history = new AnalysisHistoryService(10);
        var reports = List.of(report(QualityScorer.score(Map.of(), true, false)),
                report(QualityScorer.score(Map.of(Severity.HIGH, 1), true, false)),
                report(QualityScorer.score(Map.of(), true, true)),
                report(QualityScorer.score(Map.of(), false, true)));
        reports.forEach(r -> history.save(r, "class Main {}"));
        for (var base : reports) {
            for (var target : reports) {
                var comparison = history.compare(base.id(), target.id());
                Integer expected = base.qualityScore().partialCoverage() || target.qualityScore().partialCoverage()
                        ? null : target.qualityScore().score() - base.qualityScore().score();
                assertThat(comparison.scoreChange()).as("%s to %s", base.qualityScore(), target.qualityScore())
                        .isEqualTo(expected);
            }
        }
    }

    @Test
    void unavailableScoreAndGradeAreExplicitJsonNulls() {
        var json = new ObjectMapper().valueToTree(QualityScorer.score(Map.of(), false, true));
        assertThat(json.path("score").isNull()).isTrue();
        assertThat(json.path("grade").isNull()).isTrue();
    }

    @ParameterizedTest
    @CsvSource({"true,false,Grade A,No defects were detected", "true,true,Provisional,Additional defects may exist",
            "false,true,Quality score unavailable,No usable results"})
    void pdfDistinguishesEmptyAssessments(boolean usable, boolean partial, String label, String message)
            throws IOException {
        var bytes = new ReportPdfService().render(report(QualityScorer.score(Map.of(), usable, partial)));
        try (var reader = new PdfReader(bytes)) {
            String page = new PdfTextExtractor(reader).getTextFromPage(1).replaceAll("\\s+", " ");
            assertThat(page).contains(label, message).doesNotContain("Grade null");
            if (partial) assertThat(page).doesNotContain("Grade ");
            if (!usable) assertThat(page).doesNotContain("/100", "Provisional", "No defects were detected");
        }
    }
}
