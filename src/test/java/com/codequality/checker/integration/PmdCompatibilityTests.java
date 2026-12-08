package com.codequality.checker.integration;

import net.sourceforge.pmd.PMDConfiguration;
import net.sourceforge.pmd.PmdAnalysis;
import net.sourceforge.pmd.lang.LanguageRegistry;
import net.sourceforge.pmd.lang.document.FileId;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The build pins the ANTLR runtime to the version Hibernate needs. This checks that the PMD Java rules used by
 * the PMD & CPD Engine still load and run with that runtime. It does not test the engine itself.
 */
class PmdCompatibilityTests {
    @Test
    void pmdJavaRulesRunWithThePinnedDependencies() {
        var config = new PMDConfiguration();
        config.setDefaultLanguageVersion(LanguageRegistry.PMD.getLanguageById("java").getDefaultVersion());
        config.addRuleSet("category/java/errorprone.xml/EmptyCatchBlock");
        try (var pmd = PmdAnalysis.create(config)) {
            pmd.files().addSourceFile(FileId.fromPathLikeString("Main.java"),
                    "class Main { void run() { try { run(); } catch (RuntimeException e) { } } }");
            var report = pmd.performAnalysisAndCollectReport();
            assertThat(report.getProcessingErrors()).isEmpty();
            assertThat(report.getViolations()).hasSize(1);
        }
    }
}
