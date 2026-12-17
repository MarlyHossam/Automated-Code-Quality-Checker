package com.codequality.checker.dto;

/**
 * Quality score from 0 to 100, where 100 means no findings.
 *
 * @param score           null when no engine returned usable results, otherwise provisional if coverage is partial
 * @param grade           A to F for complete assessments, null for provisional or unavailable scores
 * @param penalty         weighted sum of findings subtracted from 100
 * @param partialCoverage true when any engine was partial, skipped, failed or timed out
 */
public record QualityScore(Integer score, String grade, int penalty, boolean partialCoverage) {
}
