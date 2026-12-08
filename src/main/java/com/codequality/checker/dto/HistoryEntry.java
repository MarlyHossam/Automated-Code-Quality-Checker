package com.codequality.checker.dto;

/** A saved analysis together with the source it analyzed, so it can be reopened in the editor. */
public record HistoryEntry(AnalysisResponse report, String sourceCode) {
}
