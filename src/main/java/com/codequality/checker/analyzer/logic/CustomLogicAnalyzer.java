package com.codequality.checker.analyzer.logic;

import com.codequality.checker.analyzer.CodeAnalyzer;
import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DetectionEngine;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class CustomLogicAnalyzer implements CodeAnalyzer {
    @Override
    public DetectionEngine engine() {
        return DetectionEngine.CUSTOM_LOGIC;
    }

    @Override
    public List<Defect> analyze(String fileName, String sourceCode) {
        // TODO Mahmoud: Implement variable-handling and logic checks.
        return List.of();
    }
}
