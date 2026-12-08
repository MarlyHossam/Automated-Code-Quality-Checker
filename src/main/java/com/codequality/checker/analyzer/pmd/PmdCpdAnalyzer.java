package com.codequality.checker.analyzer.pmd;

import com.codequality.checker.analyzer.CodeAnalyzer;
import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.DetectionEngine;
import com.codequality.checker.model.Severity;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.sourceforge.pmd.PMDConfiguration;
import net.sourceforge.pmd.PmdAnalysis;
import net.sourceforge.pmd.lang.LanguageVersion;
import net.sourceforge.pmd.lang.document.FileId;
import net.sourceforge.pmd.lang.document.TextFile;
import net.sourceforge.pmd.lang.java.JavaLanguageModule;
import net.sourceforge.pmd.lang.rule.RuleSet;
import net.sourceforge.pmd.lang.rule.RuleSetLoadException;
import net.sourceforge.pmd.reporting.Report;
import net.sourceforge.pmd.reporting.RuleViolation;
import org.springframework.stereotype.Component;

/**
 * Analyzes unused variables with PMD's default exemptions. Locals starting with
 * {@code ignored} or {@code unused} are skipped. The private-field rule excludes
 * fields named {@code serialVersionUID} or {@code serialPersistentFields}, and
 * skips fields with declaration annotations or fields declared in annotated types.
 * {@code SuppressWarnings} alone does not trigger the annotation exemption.
 */
@Component
public class PmdCpdAnalyzer implements CodeAnalyzer {
    private static final FileId SUBMISSION = FileId.fromPathLikeString("Submission.java");
    private static final LanguageVersion JAVA_21 = JavaLanguageModule.getInstance().getVersion("21");
    private static final String BEST_PRACTICES = "category/java/bestpractices.xml/";
    private static final String UNUSED_LOCAL_VARIABLE = "UnusedLocalVariable";
    private static final String UNUSED_PRIVATE_FIELD = "UnusedPrivateField";
    private static final List<String> BUILT_IN_RULES = List.of(
            BEST_PRACTICES + UNUSED_LOCAL_VARIABLE, BEST_PRACTICES + UNUSED_PRIVATE_FIELD);
    private static final Map<String, FindingDetails> FINDINGS = Map.of(
            UNUSED_LOCAL_VARIABLE, new FindingDetails("Unused local variable", DefectType.VARIABLE_DATA, Severity.LOW,
                    "Remove the unused local variable and its assignments. Preserve any expression side effects."),
            UNUSED_PRIVATE_FIELD, new FindingDetails("Unused private field", DefectType.VARIABLE_DATA, Severity.LOW,
                    "Remove the unused private field and any writes to it. Preserve any expression side effects."),
            EmptyConditionalBranchRule.NAME,
            new FindingDetails("Empty conditional branch", DefectType.LOGIC, Severity.MEDIUM,
                    "Implement the intended branch behavior or safely remove the unnecessary branch "
                            + "without changing required program behavior. Preserve any condition side effects."));

    @Override
    public DetectionEngine engine() {
        return DetectionEngine.PMD_CPD;
    }

    @Override
    public List<Defect> analyze(String fileName, String sourceCode) {
        var configuration = new PMDConfiguration();
        configuration.setDefaultLanguageVersion(JAVA_21);
        configuration.setIgnoreIncrementalAnalysis(true);
        configuration.setThreads(0);

        try (var analysis = PmdAnalysis.create(configuration)) {
            analysis.addRuleSets(analysis.newRuleSetLoader().loadFromResources(BUILT_IN_RULES));
            analysis.addRuleSet(RuleSet.forSingleRule(new EmptyConditionalBranchRule()));

            if (!analysis.files().addFile(TextFile.forCharSeq(sourceCode, SUBMISSION, JAVA_21))) {
                throw new PmdAnalysisException("PMD could not register the Java source.");
            }

            Report report = analysis.performAnalysisAndCollectReport();
            checkReport(report);
            return report.getViolations().stream()
                    .map(violation -> toDefect(fileName, violation))
                    .toList();
        } catch (RuleSetLoadException exception) {
            throw new PmdAnalysisException("PMD could not load the configured rules.", exception);
        }
    }

    private static void checkReport(Report report) {
        if (!report.getConfigurationErrors().isEmpty()) {
            Report.ConfigurationError error = report.getConfigurationErrors().getFirst();
            throw new PmdAnalysisException("PMD configuration failed for " + error.rule().getName()
                    + ". " + error.issue());
        }
        if (!report.getProcessingErrors().isEmpty()) {
            Report.ProcessingError error = report.getProcessingErrors().getFirst();
            throw new PmdAnalysisException("PMD could not analyze the Java source.", error.getError());
        }
    }

    private Defect toDefect(String fileName, RuleViolation violation) {
        FindingDetails details = FINDINGS.get(violation.getRule().getName());
        int column = violation.getBeginColumn();
        return new Defect(UUID.randomUUID(), details.name(), details.category(), details.severity(),
                fileName, violation.getBeginLine(), column > 0 ? column : null,
                violation.getDescription(), details.suggestedSolution(), engine());
    }

    private record FindingDetails(String name, DefectType category, Severity severity, String suggestedSolution) {}
}
