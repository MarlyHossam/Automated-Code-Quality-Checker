package com.codequality.checker.analyzer.pmd;

import com.codequality.checker.analyzer.CodeAnalyzer;
import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DetectionEngine;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class PmdCpdAnalyzer implements CodeAnalyzer {
    @Override
    public DetectionEngine engine() {
        return DetectionEngine.PMD_CPD;
    }

    @Override
    public List<Defect> analyze(String fileName, String sourceCode) {
        // TODO Zyad: Map PMD rule and CPD duplication findings to defects.
        return List.of();
    }
}
