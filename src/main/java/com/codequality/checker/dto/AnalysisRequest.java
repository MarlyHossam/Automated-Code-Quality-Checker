package com.codequality.checker.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record AnalysisRequest(
        @NotBlank(message = "Enter a Java file name.")
        @Size(max = 255, message = "File names must be at most 255 characters.")
        @Pattern(regexp = "(?i)[^/\\\\\\p{Cntrl}]+\\.java", message = "Use a .java file name without a directory.")
        String fileName,
        @NotBlank(message = "Enter Java source code.")
        @Size(max = 200000, message = "Source code must be at most 200,000 characters.")
        String sourceCode) {

    /** Never includes the source: Spring logs request bodies with this at DEBUG and TRACE. */
    @Override
    public String toString() {
        return "AnalysisRequest[fileName=" + fileName + ", sourceCode=" + SourceText.describe(sourceCode) + "]";
    }
}
