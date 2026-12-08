package com.codequality.checker.integration;

import com.codequality.checker.dto.AnalysisRequest;
import com.codequality.checker.dto.AnalysisResponse;
import com.codequality.checker.dto.AnalysisSummary;
import com.codequality.checker.persistence.AnalysisRecordRepository;
import com.codequality.checker.service.history.AnalysisHistoryService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.PlatformTransactionManager;

import static com.codequality.checker.integration.TestReports.report;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "analysis.history.max-records=3",
        "spring.datasource.url=jdbc:h2:mem:retention-test;DB_CLOSE_DELAY=-1"
})
class HistoryRetentionAndResilienceTests {
    @Autowired
    private AnalysisHistoryService history;

    @Test
    void keepsOnlyTheNewestRecordsAndPreservesTheFullReport() throws InterruptedException {
        AnalysisResponse last = null;
        for (int i = 1; i <= 5; i++) {
            last = history.record(new AnalysisRequest("File" + i + ".java", "class File" + i + " {}"),
                    report("File" + i + ".java"));
            Thread.sleep(5); // distinct timestamps keep the newest-first order deterministic
        }

        List<AnalysisSummary> saved = history.list();
        assertThat(saved).extracting(AnalysisSummary::fileName).containsExactly("File5.java", "File4.java", "File3.java");
        var stored = history.get(last.analysisId());
        assertThat(stored.report()).isEqualTo(last);
        assertThat(stored.sourceCode()).isEqualTo("class File5 {}");
    }

    @Test
    void analysisStillSucceedsWhenTheDatabaseIsUnavailable() {
        AnalysisRecordRepository broken = mock(AnalysisRecordRepository.class);
        when(broken.save(any())).thenThrow(new DataAccessResourceFailureException("database down"));
        var service = new AnalysisHistoryService(broken, new ObjectMapper().registerModule(new JavaTimeModule()),
                mock(PlatformTransactionManager.class), 10);

        AnalysisResponse report = report("Main.java");
        AnalysisResponse result = service.record(new AnalysisRequest("Main.java", "class Main {}"), report);

        assertThat(result).isEqualTo(report);
        assertThat(result.analysisId()).isNull();
    }
}
