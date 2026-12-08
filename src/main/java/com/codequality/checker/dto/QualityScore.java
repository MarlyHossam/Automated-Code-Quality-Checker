package com.codequality.checker.dto;

import java.util.List;

/**
 * Explainable quality score.
 *
 * @param score      0-100, or {@code null} when no engine produced findings
 * @param penalty    sum of the breakdown points
 * @param formula    the formula with the configured weights
 * @param basis      which engines the score is based on
 * @param disclaimer what the score does and does not mean
 */
public record QualityScore(Integer score, int penalty, String formula, List<ScoreLine> breakdown,
                           String basis, String disclaimer) {
}
