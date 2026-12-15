package com.codequality.checker;

import com.codequality.checker.analyzer.CodeAnalyzer;
import com.codequality.checker.dto.AnalysisRequest;
import com.codequality.checker.dto.AnalysisResponse;
import com.codequality.checker.dto.HistorySummary;
import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DetectionEngine;
import com.codequality.checker.service.AnalysisHistoryService;
import com.codequality.checker.service.AnalysisService;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** A2: history must list analyses newest first by analysis time, even when they finish out of order. */
class HistoryOrderingConcurrencyTests {
    private static final int REQUESTS = 24;

    @Test
    void listsConcurrentAnalysesNewestFirstEvenWhenEarlierOnesFinishLast() throws Exception {
        // Request i starts i * 15 ms after the first and runs (REQUESTS - i) * 15 ms, so the requests finish in the
        // reverse of the order they started. This is how concurrent requests of different sizes behave.
        var delays = new ConcurrentHashMap<String, Long>();
        CodeAnalyzer slowerWhenEarlier = new CodeAnalyzer() {
            @Override
            public DetectionEngine engine() {
                return DetectionEngine.CUSTOM_LOGIC;
            }

            @Override
            public boolean isImplemented() {
                return true;
            }

            @Override
            public List<Defect> analyze(String fileName, String sourceCode) {
                sleep(delays.get(sourceCode));
                return List.of();
            }
        };
        var service = new AnalysisService(List.of(slowerWhenEarlier), Duration.ofSeconds(30));
        var history = new AnalysisHistoryService(100);
        ExecutorService requests = Executors.newFixedThreadPool(REQUESTS);
        try {
            var futures = new ArrayList<Future<AnalysisResponse>>();
            for (int i = 0; i < REQUESTS; i++) {
                String source = "class Main" + i + " {}";
                delays.put(source, (long) (REQUESTS - i) * 15);
                futures.add(requests.submit(() -> {
                    // Same steps as AnalysisController.analyze.
                    AnalysisResponse report = service.analyze(new AnalysisRequest("Main.java", source));
                    history.save(report, source);
                    return report;
                }));
                sleep(15);
            }
            for (Future<AnalysisResponse> future : futures) {
                future.get(60, TimeUnit.SECONDS);
            }
        } finally {
            requests.shutdownNow();
            service.destroy();
        }

        List<HistorySummary> listed = history.list();
        assertThat(listed).hasSize(REQUESTS);
        assertThat(listed).extracting(HistorySummary::analyzedAt)
                .isSortedAccordingTo(Comparator.reverseOrder())
                .doesNotHaveDuplicates();
    }

    @Test
    void ordersByAnalysisTimeAndBreaksTiesByMostRecentlySaved() {
        Instant earlier = Instant.parse("2026-12-13T10:00:00Z");
        Instant later = Instant.parse("2026-12-13T10:00:01Z");
        var history = new AnalysisHistoryService(10);
        AnalysisResponse tieA = response(later);
        AnalysisResponse tieB = response(later);
        AnalysisResponse tieC = response(later);
        AnalysisResponse old = response(earlier);

        history.save(tieA, "a");
        history.save(old, "old");   // finished after tieA but started earlier
        history.save(tieB, "b");
        history.save(tieC, "c");

        assertThat(history.list()).extracting(HistorySummary::id)
                .containsExactly(tieC.id(), tieB.id(), tieA.id(), old.id());
    }

    @Test
    void evictsTheOldestAnalysisRatherThanTheLastSaved() {
        var history = new AnalysisHistoryService(2);
        AnalysisResponse newest = response(Instant.parse("2026-12-13T10:00:02Z"));
        AnalysisResponse middle = response(Instant.parse("2026-12-13T10:00:01Z"));
        AnalysisResponse oldest = response(Instant.parse("2026-12-13T10:00:00Z"));

        history.save(newest, "n");
        history.save(middle, "m");
        history.save(oldest, "o");

        assertThat(history.list()).extracting(HistorySummary::id).containsExactly(newest.id(), middle.id());
    }

    @Test
    void keepsOrderUnderConcurrentSavesWithIdenticalTimestamps() throws Exception {
        Instant same = Instant.parse("2026-12-13T10:00:00Z");
        var history = new AnalysisHistoryService(500);
        ExecutorService savers = Executors.newFixedThreadPool(16);
        try {
            var futures = new ArrayList<Future<?>>();
            for (int i = 0; i < 400; i++) {
                Instant at = i % 2 == 0 ? same : same.plusNanos(i * 1_000L);
                futures.add(savers.submit(() -> history.save(response(at), "x")));
            }
            for (Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        } finally {
            savers.shutdownNow();
        }

        List<HistorySummary> first = history.list();
        assertThat(first).hasSize(400);
        assertThat(first).extracting(HistorySummary::analyzedAt).isSortedAccordingTo(Comparator.reverseOrder());
        assertThat(history.list()).extracting(HistorySummary::id)
                .as("the order is deterministic between reads")
                .containsExactlyElementsOf(first.stream().map(HistorySummary::id).toList());
    }

    private static AnalysisResponse response(Instant analyzedAt) {
        var service = new AnalysisService(List.of());
        try {
            AnalysisResponse template = service.analyze(new AnalysisRequest("Main.java", "class Main {}"));
            return new AnalysisResponse(UUID.randomUUID(), analyzedAt, template.fileName(), template.lineCount(),
                    template.totalDefects(), template.severityCounts(), template.categoryCounts(),
                    template.defects(), template.duplicatesRemoved(), template.qualityScore(),
                    template.executionTimeMs(), template.engines(), template.engineRuns());
        } finally {
            service.destroy();
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }
}
