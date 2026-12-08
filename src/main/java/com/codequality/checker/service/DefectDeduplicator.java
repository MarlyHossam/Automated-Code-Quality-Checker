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
 *   <li>they come from the <b>same engine</b> and also have the same column and description.</li>
 * </ul>
 * So one engine can report the same rule twice on one line and both findings are kept: at different columns,
 * for example the empty {@code if} and empty {@code else} blocks in {@code if (flag) {} else {}}, or at the same
 * column with different descriptions, for example two CPD match groups that start at the same place but have
 * different token counts and occurrence ranges.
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

    /**
     * Findings judged to be one problem. Remembers the identity of every finding seen for each engine, not only
     * the kept finding.
     */
    private static final class Group {
        private final Map<DetectionEngine, Set<String>> identitiesByEngine = new EnumMap<>(DetectionEngine.class);
        private final Set<String> identitiesWithoutEngine = new HashSet<>();
        private Defect kept;

        /**
         * A new engine always joins. An engine already in the group joins only with an identity it already used,
         * so it never loses a distinct finding of its own.
         */
        boolean accepts(Defect defect) {
            Set<String> identities = identities(defect.engine());
            return identities == null || identities.isEmpty() || identities.contains(sameEngineIdentity(defect));
        }

        void add(Defect defect) {
            if (defect.engine() == null) {
                identitiesWithoutEngine.add(sameEngineIdentity(defect));
            } else {
                identitiesByEngine.computeIfAbsent(defect.engine(), engine -> new HashSet<>()).add(sameEngineIdentity(defect));
            }
            if (kept == null || defect.severity().ordinal() < kept.severity().ordinal()) {
                kept = defect;
            }
        }

        private Set<String> identities(DetectionEngine engine) {
            return engine == null ? identitiesWithoutEngine : identitiesByEngine.get(engine);
        }
    }

    /**
     * Within one engine, a finding is identified by its column and its description. Engines put details that
     * tell findings apart in the description, for example the token count and occurrence ranges of a CPD match,
     * so two CPD groups that start at the same line and column stay separate. The ID is ignored: the same finding
     * reported twice with different UUIDs is still a duplicate.
     */
    static String sameEngineIdentity(Defect defect) {
        String description = defect.description() == null ? ""
                : defect.description().trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
        return defect.columnNumber() + "|" + description;
    }

    static String key(Defect defect) {
        String name = defect.name() == null ? "" : defect.name().trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
        return defect.lineNumber() + "|" + defect.category() + "|" + name;
    }
}
