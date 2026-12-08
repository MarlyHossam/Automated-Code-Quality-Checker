package com.codequality.checker.service.dedup;

import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import java.util.Locale;
import org.springframework.stereotype.Component;

/**
 * Default duplicate rule: same file (case-insensitive), same category, same line and same normalized description.
 *
 * <p>The column is not part of the key because engines measure columns differently (for example the start of a
 * token versus the start of a statement). Findings on the same line with different categories or different
 * descriptions are therefore kept apart.
 */
@Component
public class LocationAndDescriptionKeyStrategy implements DuplicateKeyStrategy {

    record Key(String fileName, DefectType category, int lineNumber, String description) {
    }

    @Override
    public Object keyFor(Defect defect) {
        return new Key(defect.fileName() == null ? "" : defect.fileName().toLowerCase(Locale.ROOT),
                defect.category(), defect.lineNumber(), normalize(defect.description()));
    }

    /** Lowercases, removes punctuation and collapses whitespace: "Missing ';'." and "missing" + " ;" match. */
    public static String normalize(String text) {
        if (text == null) return "";
        return text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }
}
