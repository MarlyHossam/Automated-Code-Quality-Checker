package com.codequality.checker.analyzer;

import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DetectionEngine;
import java.util.List;

public interface CodeAnalyzer {
    DetectionEngine engine();

    default boolean isImplemented() {
        return false;
    }

    /** Analyze source as data. Use one-based locations. The service supplies engine attribution. */
    List<Defect> analyze(String fileName, String sourceCode);
}
