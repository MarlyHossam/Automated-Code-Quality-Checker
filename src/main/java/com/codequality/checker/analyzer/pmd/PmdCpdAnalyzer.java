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
    private static final String JAVA_RULESET = "pmd/quality-checker.xml";
    private static final Map<String, FindingDetails> FINDINGS = Map.ofEntries(
            Map.entry("UnusedLocalVariable", new FindingDetails(
                    "Unused local variable", DefectType.VARIABLE_DATA, Severity.LOW,
                    "Remove the unused local variable and its assignments. Preserve any expression side effects.")),
            Map.entry("UnusedPrivateField", new FindingDetails(
                    "Unused private field", DefectType.VARIABLE_DATA, Severity.LOW,
                    "Remove the unused private field and any writes to it. Preserve any expression side effects.")),
            Map.entry(EmptyConditionalBranchRule.NAME, new FindingDetails(
                    "Empty conditional branch", DefectType.LOGIC, Severity.MEDIUM,
                    "Implement the intended branch behavior or safely remove the unnecessary branch "
                            + "without changing required program behavior. Preserve any condition side effects.")),
            Map.entry("ClassNamingConventions", naming("Poor type naming convention",
                    "Use PascalCase for the type name and update its references consistently.")),
            Map.entry("MethodNamingConventions", naming("Poor method naming convention",
                    "Use camelCase for ordinary methods and follow the framework convention for test methods. "
                            + "Update callers and overrides consistently.")),
            Map.entry("FieldNamingConventions", naming("Poor field naming convention",
                    "Use camelCase for nonconstant fields and UPPER_CASE for constants. Update field references.")),
            Map.entry("LocalVariableNamingConventions", naming("Poor local variable naming convention",
                    "Use camelCase for the local variable and update all references to it.")),
            Map.entry("FormalParameterNamingConventions", naming("Poor parameter naming convention",
                    "Use camelCase for the parameter and update its references consistently.")),
            Map.entry("TypeParameterNamingConventions", naming("Poor type parameter naming convention",
                    "Use a single uppercase letter for the type parameter and update its references.")),
            Map.entry("AvoidDeeplyNestedIfStmts", new FindingDetails(
                    "Excessive nested conditional statements", DefectType.MAINTAINABILITY, Severity.MEDIUM,
                    "Simplify the nested conditions with guard clauses, extracted methods, "
                            + "or equivalent restructuring that preserves behavior.")),
            Map.entry("NcssCount", new FindingDetails("Long method", DefectType.MAINTAINABILITY, Severity.MEDIUM,
                    "Split the method into smaller, cohesive methods with clearly defined responsibilities.")),
            Map.entry("ExcessiveParameterList", new FindingDetails(
                    "Excessive method parameters", DefectType.MAINTAINABILITY, Severity.MEDIUM,
                    "Group related values into cohesive objects, simplify responsibilities, "
                            + "or redesign the method interface to reduce the number of parameters.")),
            Map.entry("MissingDocumentation", new FindingDetails(
                    "Missing documentation", DefectType.MAINTAINABILITY, Severity.LOW,
                    "Add Javadoc describing the declaration's purpose and document each formal parameter "
                            + "and the return value where applicable.")),
            Map.entry("InsufficientDocumentation", new FindingDetails(
                    "Insufficient documentation", DefectType.MAINTAINABILITY, Severity.LOW,
                    "Fill in the empty Javadoc or add the missing tags. Give each required parameter "
                            + "and return value a description where applicable.")));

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
            analysis.addRuleSet(analysis.newRuleSetLoader().loadFromResource(JAVA_RULESET));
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

    private static FindingDetails naming(String name, String suggestedSolution) {
        return new FindingDetails(name, DefectType.MAINTAINABILITY, Severity.LOW, suggestedSolution);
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
