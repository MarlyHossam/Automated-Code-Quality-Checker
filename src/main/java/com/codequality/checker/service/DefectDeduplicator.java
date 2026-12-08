package com.codequality.checker.service;

import com.codequality.checker.model.Defect;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Removes findings that report the same problem twice, within one engine or across engines.
 * Two findings are duplicates when they have the same line, category and name (case and spacing ignored).
 * Columns are ignored because engines locate the same problem at different columns.
 * The most severe finding is kept; on a tie, the first one is kept.
 */
public final class DefectDeduplicator {
    private DefectDeduplicator() {
    }

    public static List<Defect> deduplicate(List<Defect> defects) {
        Map<String, Defect> kept = new LinkedHashMap<>();
        for (Defect defect : defects) {
            kept.merge(key(defect), defect, (first, second) ->
                    second.severity().ordinal() < first.severity().ordinal() ? second : first);
        }
        return List.copyOf(kept.values());
    }

    static String key(Defect defect) {
        String name = defect.name() == null ? "" : defect.name().trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
        return defect.lineNumber() + "|" + defect.category() + "|" + name;
    }
}
