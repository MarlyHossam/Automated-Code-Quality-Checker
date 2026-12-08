package com.codequality.checker.analyzer.pmd;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.codequality.checker.analyzer.CodeAnalyzer;
import com.codequality.checker.dto.AnalysisRequest;
import com.codequality.checker.dto.AnalysisResponse;
import com.codequality.checker.dto.EngineRun;
import com.codequality.checker.dto.EngineStatus;
import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DetectionEngine;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PmdCpdActivationTests {
    @Autowired
    private TestRestTemplate client;

    @Autowired
    private List<CodeAnalyzer> analyzers;

    @Test
    void discoversOnePmdCpdComponentAndRunsItAlongsideCustomLogic() {
        assertThat(analyzers).filteredOn(analyzer -> analyzer.engine() == DetectionEngine.PMD_CPD)
                .singleElement().isInstanceOf(PmdCpdAnalyzer.class);
        String source = PmdCpdDuplicationTests.repeated(
                PmdCpdDuplicationTests.block("accept", 0, "counter + 7"), 2) + """
                class Other {
                    void check() {
                        if (false) {}
                    }
                }
                """;

        var response = client.postForEntity("/api/analyze", new AnalysisRequest("Candidate.java", source),
                AnalysisResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        var report = response.getBody();
        assertThat(report).isNotNull();
        assertThat(report.engines()).extracting(EngineStatus::id, EngineStatus::implemented)
                .containsExactly(tuple(DetectionEngine.JAVA_COMPILER, true), tuple(DetectionEngine.CUSTOM_LOGIC, true),
                        tuple(DetectionEngine.PMD_CPD, true));
        assertThat(report.engineRuns()).extracting(EngineRun::id, EngineRun::status, EngineRun::defectsFound)
                .containsExactly(tuple(DetectionEngine.JAVA_COMPILER, EngineRun.Status.COMPLETED, 0),
                        tuple(DetectionEngine.CUSTOM_LOGIC, EngineRun.Status.COMPLETED, 1),
                        tuple(DetectionEngine.PMD_CPD, EngineRun.Status.COMPLETED, 2));
        assertThat(report.defects()).extracting(Defect::name, Defect::engine).containsExactlyInAnyOrder(
                tuple("Duplicate code block", DetectionEngine.PMD_CPD),
                tuple("Empty conditional branch", DetectionEngine.PMD_CPD),
                tuple("Constant condition", DetectionEngine.CUSTOM_LOGIC));
    }
}
