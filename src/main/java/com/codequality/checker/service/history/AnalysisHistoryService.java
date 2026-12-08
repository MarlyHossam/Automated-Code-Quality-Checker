package com.codequality.checker.service.history;

import com.codequality.checker.dto.AnalysisRequest;
import com.codequality.checker.dto.AnalysisResponse;
import com.codequality.checker.dto.AnalysisSummary;
import com.codequality.checker.dto.StoredAnalysis;
import com.codequality.checker.model.Severity;
import com.codequality.checker.persistence.AnalysisRecord;
import com.codequality.checker.persistence.AnalysisRecordRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Saves and retrieves analyses. History is shared by everyone using this server: the application has no
 * user accounts. Only the newest {@code analysis.history.max-records} analyses are kept.
 */
@Service
public class AnalysisHistoryService {
    private static final Logger log = LoggerFactory.getLogger(AnalysisHistoryService.class);

    private final AnalysisRecordRepository repository;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactions;
    private final int maxRecords;

    public AnalysisHistoryService(AnalysisRecordRepository repository, ObjectMapper objectMapper,
                                  PlatformTransactionManager transactionManager,
                                  @Value("${analysis.history.max-records:200}") int maxRecords) {
        if (maxRecords < 1) {
            throw new IllegalArgumentException("analysis.history.max-records must be at least 1");
        }
        this.repository = repository;
        this.objectMapper = objectMapper;
        this.transactions = new TransactionTemplate(transactionManager);
        this.maxRecords = maxRecords;
    }

    /**
     * Saves a report and returns it with its history identifier. Saving is best effort: if the database is
     * unavailable the analysis result is still returned, without an identifier, and the failure is logged.
     */
    public AnalysisResponse record(AnalysisRequest request, AnalysisResponse report) {
        AnalysisResponse saved = report.withAnalysisId(UUID.randomUUID());
        try {
            String json = objectMapper.writeValueAsString(saved);
            var counts = saved.severityCounts();
            var entity = new AnalysisRecord(saved.analysisId(), saved.fileName(), saved.analyzedAt(),
                    saved.status(), saved.quality().score(), saved.totalDefects(),
                    counts.getOrDefault(Severity.HIGH, 0), counts.getOrDefault(Severity.MEDIUM, 0),
                    counts.getOrDefault(Severity.LOW, 0), request.sourceCode(), json);
            transactions.executeWithoutResult(status -> {
                repository.save(entity);
                enforceRetention();
            });
            return saved;
        } catch (JsonProcessingException | RuntimeException failure) {
            log.error("Could not save analysis of {} to the history", report.fileName(), failure);
            return report;
        }
    }

    public List<AnalysisSummary> list() {
        return repository.findSummaries(PageRequest.of(0, maxRecords));
    }

    public AnalysisSummary summary(UUID id) {
        return repository.findSummary(id).orElseThrow(() -> new AnalysisNotFoundException(id));
    }

    public StoredAnalysis get(UUID id) {
        AnalysisRecord entity = repository.findById(id).orElseThrow(() -> new AnalysisNotFoundException(id));
        try {
            return new StoredAnalysis(objectMapper.readValue(entity.getReportJson(), AnalysisResponse.class),
                    entity.getSourceCode());
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Stored analysis " + id + " could not be read", failure);
        }
    }

    public void delete(UUID id) {
        if (!repository.existsById(id)) {
            throw new AnalysisNotFoundException(id);
        }
        repository.deleteById(id);
    }

    private void enforceRetention() {
        List<UUID> excess;
        while (!(excess = repository.findIdsNewestFirst(PageRequest.of(1, maxRecords))).isEmpty()) {
            repository.deleteAllByIdInBatch(excess);
        }
    }
}
