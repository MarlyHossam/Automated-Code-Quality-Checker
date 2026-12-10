package com.codequality.checker.analyzer.pmd;

import com.codequality.checker.analyzer.CodeAnalyzer;
import com.codequality.checker.analyzer.EngineAnalysisResult;
import com.codequality.checker.analyzer.EngineAnalysisStatus;
import com.codequality.checker.analyzer.MissingSemicolonRecovery;
import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.DetectionEngine;
import com.codequality.checker.model.Severity;
import java.util.List;
import java.util.UUID;
import net.sourceforge.pmd.PMDConfiguration;
import net.sourceforge.pmd.PmdAnalysis;
import net.sourceforge.pmd.lang.document.FileId;
import net.sourceforge.pmd.lang.rule.RuleSet;
import org.springframework.stereotype.Component;

@Component
public class PmdCpdAnalyzer implements CodeAnalyzer {
    @Override
    public DetectionEngine engine() {
        return DetectionEngine.PMD_CPD;
    }

    @Override
    public boolean isImplemented() {
        return true;
    }

    @Override
    public List<Defect> analyze(String fileName, String sourceCode) {
        return analyzeWithStatus(fileName, sourceCode).defects();
    }

    @Override
    public EngineAnalysisResult analyzeWithStatus(String fileName, String sourceCode) {
        var result = analyzeSource(fileName, sourceCode);
        if (result.status() == EngineAnalysisStatus.PARTIAL) {
            var recovery = MissingSemicolonRecovery.tryRepair(sourceCode);
            if (recovery.isPresent()) {
                var repair = recovery.orElseThrow();
                var repaired = analyzeSource(fileName, repair.source());
                if (repaired.status() == EngineAnalysisStatus.SUCCESS) {
                    return EngineAnalysisResult.partial(repaired.defects().stream().map(repair::restoreLocation).toList(),
                            "PMD checks ran on a copy with missing semicolons restored.");
                }
            }
        }
        return result;
    }

    private EngineAnalysisResult analyzeSource(String fileName, String sourceCode) {
        var config = new PMDConfiguration();
        config.setForceLanguageVersion(config.getLanguageRegistry().getLanguageVersionById("java", "21"));
        config.setThreads(0);
        config.setIgnoreIncrementalAnalysis(true);
        config.addRuleSet("category/java/codestyle.xml/MethodNamingConventions");
        try (var pmd = PmdAnalysis.create(config)) {
            var unusedLocals = new UnusedLocalVariableCheck();
            unusedLocals.setLanguage(config.getLanguageRegistry().getLanguageById("java"));
            unusedLocals.setName("UnusedLocalVariable");
            unusedLocals.setMessage("Avoid unused local variables such as ''{0}''.");
            pmd.addRuleSet(RuleSet.forSingleRule(unusedLocals));
            pmd.files().addSourceFile(FileId.fromPathLikeString(fileName), sourceCode);
            var report = pmd.performAnalysisAndCollectReport();
            var defects = report.getViolations().stream().map(violation -> {
                boolean unused = violation.getRule().getName().equals("UnusedLocalVariable");
                return new Defect(UUID.randomUUID(), unused ? "Unused local variable" : "Invalid method naming",
                        unused ? DefectType.VARIABLE_DATA : DefectType.MAINTAINABILITY, Severity.LOW,
                        fileName, violation.getBeginLine(), violation.getBeginColumn(), violation.getDescription(),
                        unused ? "Remove the unused variable or use its value."
                                : "Rename the method using lower camel case and update its callers.");
            }).toList();
            if (!report.getProcessingErrors().isEmpty() || !report.getConfigurationErrors().isEmpty()) {
                return EngineAnalysisResult.partial(defects, "PMD could not complete its checks for this source.");
            }
            return EngineAnalysisResult.success(defects);
        }
    }
}
