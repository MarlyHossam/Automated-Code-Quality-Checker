package com.codequality.checker.analyzer.pmd;

import com.codequality.checker.analyzer.CodeAnalyzer;
import com.codequality.checker.analyzer.EngineAnalysisResult;
import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.DetectionEngine;
import com.codequality.checker.model.Severity;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.function.Supplier;
import net.sourceforge.pmd.PMDConfiguration;
import net.sourceforge.pmd.PmdAnalysis;
import net.sourceforge.pmd.lang.LanguageVersion;
import net.sourceforge.pmd.lang.ast.ParseException;
import net.sourceforge.pmd.lang.document.FileId;
import net.sourceforge.pmd.lang.document.TextFile;
import net.sourceforge.pmd.lang.java.JavaLanguageModule;
import net.sourceforge.pmd.lang.rule.RuleSet;
import net.sourceforge.pmd.lang.rule.RuleSetLoadException;
import net.sourceforge.pmd.reporting.Report;
import net.sourceforge.pmd.reporting.RuleViolation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Runs PMD rules and CPD on one in-memory Java submission.
 * PMD's default unused-variable exemptions apply. Locals starting with
 * {@code ignored} or {@code unused} are skipped. The private-field rule excludes
 * fields named {@code serialVersionUID} or {@code serialPersistentFields}, and
 * skips fields with declaration annotations or fields declared in annotated types.
 * {@code SuppressWarnings} alone does not trigger the annotation exemption.
 */
@Component
public class PmdCpdAnalyzer implements CodeAnalyzer {
    static final FileId SUBMISSION = FileId.fromPathLikeString("Submission.java");
    static final LanguageVersion JAVA_21 = JavaLanguageModule.getInstance().getVersion("21");
    private static final Logger LOG = LoggerFactory.getLogger(PmdCpdAnalyzer.class);
    private static final String JAVA_RULESET = "pmd/quality-checker.xml";
    private static final Map<String, FindingDetails> FINDINGS = Map.ofEntries(
            Map.entry("UnusedLocalVariable", new FindingDetails(
                    "Unused local variable", DefectType.VARIABLE_DATA, Severity.LOW,
                    "Remove the unused local variable and its assignments when safe. "
                            + "Preserve side effects, including automatic resource cleanup.")),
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
            Map.entry(OrdinaryCommentRule.NAME, new FindingDetails(
                    "Insufficient comment", DefectType.MAINTAINABILITY, Severity.LOW,
                    "Explain the purpose of the comment or remove it.")),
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
    public boolean isImplemented() {
        return true;
    }

    @Override
    public EngineAnalysisResult analyzeWithStatus(String fileName, String sourceCode) {
        var outcome = analyzeStages(fileName, sourceCode);
        if (outcome.completed()) {
            return EngineAnalysisResult.success(outcome.findings());
        }
        if (outcome.partial()) {
            return EngineAnalysisResult.partial(outcome.findings(), outcome.message());
        }
        return EngineAnalysisResult.failed(outcome.message());
    }

    /** Retains the exception behavior for callers that still use the list API directly. */
    @Override
    public List<Defect> analyze(String fileName, String sourceCode) {
        PmdCpdOutcome outcome = analyzeStages(fileName, sourceCode);
        if (outcome.completed()) {
            return outcome.findings();
        }
        if (outcome.pmdParseFailed()) {
            Throwable failure = outcome.pmd().failure();
            throw new PmdAnalysisException("PMD could not analyze the Java source.",
                    failure instanceof ParseException ? failure : failure.getCause());
        }
        // The legacy caller receives a failure and has no channel for partial findings.
        if (outcome.pmd().completed()) {
            throw new PmdAnalysisException("Duplicate code checks could not be completed.", outcome.cpd().failure());
        }
        String message = outcome.cpd().completed() ? "PMD rules could not be completed."
                : "PMD rules and duplicate code checks could not be completed.";
        throw new PmdAnalysisException(message, outcome.pmd().failure());
    }

    PmdCpdOutcome analyzeStages(String fileName, String sourceCode) {
        var pmd = runStage("PMD", () -> new PmdCpdOutcome.Stage(analyzePmd(fileName, sourceCode), null));
        var cpd = runStage("CPD", () -> analyzeCpd(fileName, sourceCode));
        return new PmdCpdOutcome(pmd, cpd);
    }

    PmdCpdOutcome.Stage analyzeCpd(String fileName, String sourceCode) {
        return CpdDuplicateDetector.analyze(fileName, sourceCode);
    }

    private static PmdCpdOutcome.Stage runStage(String name, Supplier<PmdCpdOutcome.Stage> stage) {
        checkCancelled();
        PmdCpdOutcome.Stage result;
        try {
            result = stage.get();
        } catch (CancellationException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            result = new PmdCpdOutcome.Stage(List.of(), exception);
        }
        checkCancelled();
        if (!result.completed()) {
            Throwable failure = result.failure();
            Throwable detail = failure.getCause() == null ? failure : failure.getCause();
            LOG.warn("{} stage did not complete ({})", name, detail.getClass().getSimpleName());
        }
        return result;
    }

    static void checkCancelled() {
        if (Thread.currentThread().isInterrupted()) {
            throw new CancellationException("PMD and duplicate code checks were interrupted.");
        }
    }

    List<Defect> analyzePmd(String fileName, String sourceCode) {
        checkCancelled();
        var configuration = new PMDConfiguration();
        configuration.setDefaultLanguageVersion(JAVA_21);
        configuration.setIgnoreIncrementalAnalysis(true);
        configuration.setThreads(0);

        try (var analysis = PmdAnalysis.create(configuration)) {
            analysis.addRuleSet(analysis.newRuleSetLoader().loadFromResource(JAVA_RULESET));
            analysis.addRuleSet(RuleSet.forSingleRule(new EmptyConditionalBranchRule()));
            analysis.addRuleSet(RuleSet.forSingleRule(new OrdinaryCommentRule()));

            if (!analysis.files().addFile(TextFile.forCharSeq(sourceCode, SUBMISSION, JAVA_21))) {
                throw new PmdAnalysisException("PMD could not register the Java source.");
            }

            Report report = analysis.performAnalysisAndCollectReport();
            checkCancelled();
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
            throw new PmdAnalysisException("PMD could not apply the configured rules.",
                    new IllegalStateException("Configuration failed for " + error.rule().getName() + ". " + error.issue()));
        }
        if (!report.getProcessingErrors().isEmpty()) {
            Report.ProcessingError error = report.getProcessingErrors().getFirst();
            if (error.getError() instanceof Error failure) {
                throw failure;
            }
            throw new PmdAnalysisException("PMD could not analyze the Java source.", error.getError());
        }
    }

    private Defect toDefect(String fileName, RuleViolation violation) {
        FindingDetails details = FINDINGS.get(violation.getRule().getName());
        int column = violation.getBeginColumn();
        return new Defect(UUID.randomUUID(), details.name(), details.category(), details.severity(),
                fileName, violation.getBeginLine(), column > 0 ? column : null,
                violation.getDescription(), details.suggestedSolution());
    }

    private record FindingDetails(String name, DefectType category, Severity severity, String suggestedSolution) {}
}
