package com.codequality.checker.dto;

/**
 * Quality score from 0 to 100, where 100 means no findings.
 *
 * @param score           null when no engine completed, because quality is then undetermined
 * @param grade           A to F, or null when the score is null
 * @param penalty         weighted sum of findings subtracted from 100
 * @param partialCoverage true when at least one engine was skipped, failed or timed out
 */
public record QualityScore(Integer score, String grade, int penalty, boolean partialCoverage) {
}
