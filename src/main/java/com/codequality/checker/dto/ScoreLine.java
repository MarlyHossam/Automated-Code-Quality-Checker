package com.codequality.checker.dto;

import com.codequality.checker.model.Severity;

/** One row of the score breakdown: {@code points = count x weight}. */
public record ScoreLine(Severity severity, int count, int weight, int points) {
}
