package com.codequality.checker.service;

import com.codequality.checker.dto.AnalysisComparison;
import com.codequality.checker.dto.AnalysisResponse;
import com.codequality.checker.dto.HistoryEntry;
import com.codequality.checker.dto.HistorySummary;
import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.Severity;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Keeps the most recent analyses in memory, newest first. History is lost when the server stops.
 *
 * <p>Newest means the latest {@code analyzedAt}, the time the analysis started, not the time it was saved:
 * concurrent analyses of different sizes finish out of order. Entries with the same {@code analyzedAt} are ordered
 * by a sequence number taken when they are saved, most recently saved first, so the order is always total and
 * deterministic. When the history is full, the oldest analysis is removed.
 */
@Service
public class AnalysisHistoryService {
    private static final Comparator<Stored> NEWEST_FIRST = Comparator
            .comparing((Stored stored) -> stored.entry().report().analyzedAt(), Comparator.reverseOrder())
            .thenComparing(Stored::sequence, Comparator.reverseOrder());

    private final int capacity;
    private final TreeSet<Stored> entries = new TreeSet<>(NEWEST_FIRST);
    private long nextSequence;

    public AnalysisHistoryService(@Value("${checker.history.capacity:50}") int capacity) {
        if (capacity < 1) {
            throw new IllegalArgumentException("checker.history.capacity must be at least 1");
        }
        this.capacity = capacity;
    }

    public synchronized void save(AnalysisResponse report, String sourceCode) {
        entries.add(new Stored(new HistoryEntry(report, sourceCode), nextSequence++));
        while (entries.size() > capacity) {
            entries.pollLast();
        }
    }

    public synchronized List<HistorySummary> list() {
        return entries.stream().map(stored -> HistorySummary.of(stored.entry().report())).toList();
    }

    public synchronized HistoryEntry find(UUID id) {
        return entries.stream().map(Stored::entry).filter(entry -> entry.report().id().equals(id)).findFirst()
                .orElseThrow(() -> new AnalysisNotFoundException(id));
    }

    public synchronized void clear() {
        entries.clear();
    }

    public int capacity() {
        return capacity;
    }

    public AnalysisComparison compare(UUID baseId, UUID targetId) {
        HistoryEntry baseEntry = find(baseId);
        HistoryEntry targetEntry = find(targetId);
        AnalysisResponse base = baseEntry.report();
        AnalysisResponse target = targetEntry.report();

        Map<String, Deque<Defect>> unmatchedBase = new HashMap<>();
        for (Defect defect : base.defects()) {
            unmatchedBase.computeIfAbsent(fingerprint(defect, baseEntry.sourceCode()), key -> new ArrayDeque<>()).add(defect);
        }
        var newDefects = new ArrayList<Defect>();
        int unchanged = 0;
        for (Defect defect : target.defects()) {
            Deque<Defect> matches = unmatchedBase.get(fingerprint(defect, targetEntry.sourceCode()));
            if (matches != null && !matches.isEmpty()) {
                matches.removeFirst();
                unchanged++;
            } else {
                newDefects.add(defect);
            }
        }
        // Keep resolved findings in the base report's order.
        var resolved = new ArrayList<Defect>();
        for (Defect defect : base.defects()) {
            Deque<Defect> remaining = unmatchedBase.get(fingerprint(defect, baseEntry.sourceCode()));
            if (remaining.contains(defect)) {
                resolved.add(defect);
            }
        }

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
        Integer baseScore = base.qualityScore().score();
        Integer targetScore = target.qualityScore().score();
        boolean comparable = baseScore != null && targetScore != null
                && !base.qualityScore().partialCoverage() && !target.qualityScore().partialCoverage();
        Integer scoreChange = comparable ? targetScore - baseScore : null;

        return new AnalysisComparison(HistorySummary.of(base), HistorySummary.of(target), scoreChange,
                target.totalDefects() - base.totalDefects(), severityChanges, categoryChanges,
                List.copyOf(newDefects), List.copyOf(resolved), unchanged);
    }

    /**
     * Ignores line and column so a finding still matches after code above it moves. A CPD group is matched by its
     * duplicated content instead, because its description lists the occurrence positions (see {@link CpdGroupIdentity}).
     */
    private static String fingerprint(Defect defect, String source) {
        Optional<String> duplicateCode = CpdGroupIdentity.of(defect, source);
        if (duplicateCode.isPresent()) {
            return duplicateCode.get();
        }
        return defect.engine() + "|" + defect.category() + "|"
                + Objects.toString(defect.name(), "").trim().toLowerCase(Locale.ROOT) + "|"
                + Objects.toString(defect.description(), "").trim();
    }

    /** A saved entry with the sequence number that breaks ties between equal analysis times. */
    private record Stored(HistoryEntry entry, long sequence) {
    }
}
