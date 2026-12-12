package com.codequality.checker.dto;

/** A saved analysis together with the source it analyzed, so it can be reopened in the editor. */
public record HistoryEntry(AnalysisResponse report, String sourceCode) {

    /** Never includes the source: Spring logs response bodies with this at DEBUG and TRACE. */
    @Override
    public String toString() {
        return "HistoryEntry[report=" + report + ", sourceCode=" + SourceText.describe(sourceCode) + "]";
    }
}
