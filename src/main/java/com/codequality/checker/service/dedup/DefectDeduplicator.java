package com.codequality.checker.service.dedup;

import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DetectionEngine;
import com.codequality.checker.model.Severity;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Merges findings that describe the same issue, as decided by a {@link DuplicateKeyStrategy}.
 *
 * <p>A merged finding keeps the first finding's identity and text, the first non-null column, the highest severity
 * reported, the first reporting engine as {@code engine}, and every reporting engine in {@code detectedBy}.
 * Input order is preserved, so the "first" finding comes from the first engine in {@link DetectionEngine} order.
 */
@Component
public class DefectDeduplicator {
    private final DuplicateKeyStrategy strategy;
    private final boolean enabled;

    public DefectDeduplicator(DuplicateKeyStrategy strategy,
                              @Value("${analysis.deduplication.enabled:true}") boolean enabled) {
        this.strategy = strategy;
        this.enabled = enabled;
    }

    public record Result(List<Defect> defects, int duplicatesRemoved) {
    }

    public Result deduplicate(List<Defect> defects) {
        if (!enabled) {
            return new Result(List.copyOf(defects), 0);
        }
        Map<Object, Defect> unique = new LinkedHashMap<>();
        for (Defect defect : defects) {
            unique.merge(strategy.keyFor(defect), defect, DefectDeduplicator::merge);
        }
        return new Result(List.copyOf(unique.values()), defects.size() - unique.size());
    }

    static Defect merge(Defect kept, Defect duplicate) {
        var engines = new LinkedHashSet<DetectionEngine>(kept.detectedBy());
        engines.addAll(duplicate.detectedBy());
        Severity severity = duplicate.severity().compareTo(kept.severity()) < 0 ? duplicate.severity() : kept.severity();
        Integer column = kept.columnNumber() != null ? kept.columnNumber() : duplicate.columnNumber();
        return new Defect(kept.id(), kept.name(), kept.category(), severity, kept.fileName(), kept.lineNumber(),
                column, kept.description(), kept.suggestedSolution(),
                kept.engine() != null ? kept.engine() : duplicate.engine(), new ArrayList<>(engines));
    }
}
