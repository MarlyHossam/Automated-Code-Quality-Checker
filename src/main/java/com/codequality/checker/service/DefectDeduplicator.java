package com.codequality.checker.service;

import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DetectionEngine;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Removes findings that report the same problem twice.
 *
 * <p>Two findings are duplicates when they have the same line, category and name (case and spacing ignored) and:
 * <ul>
 *   <li>they come from <b>different engines</b> (columns are ignored, because engines locate the same problem at
 *       different columns), or</li>
 *   <li>they come from the <b>same engine</b> and also have the same column.</li>
 * </ul>
 * So one engine can report the same rule twice on one line at different columns, for example the empty
 * {@code if} and empty {@code else} blocks in {@code if (flag) {} else {}}, or two CPD match groups starting on
 * one line, and both findings are kept.
 *
 * <p>The most severe finding is kept; on a tie, the first one is kept. Report order is preserved.
 */
public final class DefectDeduplicator {
    private DefectDeduplicator() {
    }

    public static List<Defect> deduplicate(List<Defect> defects) {
        Map<String, List<Group>> groupsByKey = new LinkedHashMap<>();
        List<Group> groups = new ArrayList<>();
        for (Defect defect : defects) {
            List<Group> candidates = groupsByKey.computeIfAbsent(key(defect), key -> new ArrayList<>());
            Group match = candidates.stream().filter(group -> group.accepts(defect)).findFirst().orElse(null);
            if (match == null) {
                match = new Group();
                candidates.add(match);
                groups.add(match);
            }
            match.add(defect);
        }
        return groups.stream().map(group -> group.kept).toList();
    }

    /** Findings judged to be one problem. Remembers every engine and column seen, not only the kept finding. */
    private static final class Group {
        private final Map<DetectionEngine, Set<Integer>> columnsByEngine = new EnumMap<>(DetectionEngine.class);
        private final Set<Integer> columnsWithoutEngine = new HashSet<>();
        private Defect kept;

        /** A new engine always joins; an engine already in the group joins only at a column it already used. */
        boolean accepts(Defect defect) {
            Set<Integer> columns = defect.engine() == null ? columnsWithoutEngine : columnsByEngine.get(defect.engine());
            return columns == null || columns.isEmpty() || columns.contains(defect.columnNumber());
        }

        void add(Defect defect) {
            if (defect.engine() == null) {
                columnsWithoutEngine.add(defect.columnNumber());
            } else {
                columnsByEngine.computeIfAbsent(defect.engine(), engine -> new HashSet<>()).add(defect.columnNumber());
            }
            if (kept == null || defect.severity().ordinal() < kept.severity().ordinal()) {
                kept = defect;
            }
        }
    }

    static String key(Defect defect) {
        String name = defect.name() == null ? "" : defect.name().trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
        return defect.lineNumber() + "|" + defect.category() + "|" + name;
    }
}
