package com.codequality.checker.analyzer.compiler;

import com.codequality.checker.analyzer.CodeAnalyzer;
import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DetectionEngine;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class JavaCompilerAnalyzer implements CodeAnalyzer {
    @Override
    public DetectionEngine engine() {
        return DetectionEngine.JAVA_COMPILER;
    }

    @Override
    public List<Defect> analyze(String fileName, String sourceCode) {
        // TODO Marly: Map Java Compiler API diagnostics to defects. Disable annotation processing.
        return List.of();
    }
}
