package com.codequality.checker.service;

import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DetectionEngine;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Location-independent identity of a CPD duplicate-code finding, used when comparing two saved analyses.
 *
 * <p>A CPD finding's description lists where each occurrence is, so it changes whenever the duplicated code moves.
 * This identity uses what stays the same instead: the file, the matching token count, the number of occurrences and
 * a hash of the duplicated code itself, read from the analyzed source at the first occurrence with whitespace
 * removed. Moving or re-indenting the duplicated code keeps the identity; changing its content changes it.
 *
 * <p>The token count and occurrence ranges are read from the description text produced by
 * {@code CpdDuplicateDetector}, because the finding has no structured fields for them. If that text cannot be read,
 * {@link #of} returns empty and the caller falls back to its usual matching.
 */
final class CpdGroupIdentity {
    private static final Pattern SUMMARY = Pattern.compile("containing (\\d+) matching tokens appears (\\d+) times");
    private static final Pattern OCCURRENCES = Pattern.compile("Occurrences \\(line:column\\): (.+)$");
    private static final Pattern RANGE = Pattern.compile("(\\d+)(?::(\\d+))?-(\\d+)(?::(\\d+))?");

    private CpdGroupIdentity() {
    }

    static Optional<String> of(Defect defect, String source) {
        if (defect.engine() != DetectionEngine.PMD_CPD || defect.description() == null || source == null) {
            return Optional.empty();
        }
        Matcher summary = SUMMARY.matcher(defect.description());
        Matcher occurrences = OCCURRENCES.matcher(defect.description());
        if (!summary.find() || !occurrences.find()) {
            return Optional.empty();
        }
        Matcher range = RANGE.matcher(occurrences.group(1));
        if (!range.find()) {
            return Optional.empty();
        }
        return firstOccurrence(source, range).map(code -> String.join("|", "CPD",
                String.valueOf(defect.category()), String.valueOf(defect.fileName()),
                summary.group(1), summary.group(2), sha256(code.replaceAll("\\s+", ""))));
    }

    /** Text from the start position (inclusive) to the end position (exclusive), as CPD reports them. */
    private static Optional<String> firstOccurrence(String source, Matcher range) {
        String[] lines = source.split("\\R", -1);
        int startLine = Integer.parseInt(range.group(1));
        int endLine = Integer.parseInt(range.group(3));
        if (startLine < 1 || endLine < startLine || endLine > lines.length) {
            return Optional.empty();
        }
        int startColumn = range.group(2) == null ? 1 : Integer.parseInt(range.group(2));
        int endColumn = range.group(4) == null ? lines[endLine - 1].length() + 1 : Integer.parseInt(range.group(4));

        var code = new StringBuilder();
        for (int line = startLine; line <= endLine; line++) {
            String text = lines[line - 1];
            int from = line == startLine ? clamp(startColumn - 1, text) : 0;
            int to = line == endLine ? clamp(endColumn - 1, text) : text.length();
            if (from < to) {
                code.append(text, from, to);
            }
            code.append('\n');
        }
        return Optional.of(code.toString());
    }

    private static int clamp(int index, String text) {
        return Math.max(0, Math.min(index, text.length()));
    }

    private static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by every Java platform", impossible);
        }
    }
}
