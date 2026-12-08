package com.codequality.checker.dto;

/** A saved report together with the source it was produced from, so the report can be reopened. */
public record StoredAnalysis(AnalysisResponse report, String sourceCode) {
}
