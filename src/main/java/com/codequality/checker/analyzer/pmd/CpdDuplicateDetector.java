package com.codequality.checker.analyzer.pmd;

import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.DetectionEngine;
import com.codequality.checker.model.Severity;
import java.io.IOException;
import java.util.Comparator;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import net.sourceforge.pmd.cpd.CPDConfiguration;
import net.sourceforge.pmd.cpd.CPDListener;
import net.sourceforge.pmd.cpd.CPDReport;
import net.sourceforge.pmd.cpd.CpdAnalysis;
import net.sourceforge.pmd.cpd.Mark;
import net.sourceforge.pmd.cpd.Match;
import net.sourceforge.pmd.lang.document.FileLocation;
import net.sourceforge.pmd.lang.document.TextFile;
import net.sourceforge.pmd.util.log.PmdReporter;

final class CpdDuplicateDetector {
    private static final int MINIMUM_TOKENS = 30;
    private static final String SUGGESTION = "Extract the repeated implementation into a reusable method "
            + "or appropriate shared component, and replace the duplicated code with calls to it while preserving behavior.";

    private CpdDuplicateDetector() {}

    static CPDConfiguration configuration() {
        var configuration = new CPDConfiguration();
        configuration.setOnlyRecognizeLanguage(PmdCpdAnalyzer.JAVA_21.getLanguage());
        configuration.setDefaultLanguageVersion(PmdCpdAnalyzer.JAVA_21);
        configuration.setMinimumTileSize(MINIMUM_TOKENS);
        configuration.setIgnoreIdentifiers(false);
        configuration.setIgnoreLiterals(false);
        configuration.setIgnoreAnnotations(false);
        // The caller inspects CPD report errors and logs their types without printing source excerpts.
        configuration.setReporter(PmdReporter.quiet());
        return configuration;
    }

    static PmdCpdOutcome.Stage analyze(String fileName, String sourceCode) {
        PmdCpdAnalyzer.checkCancelled();
        try (var analysis = CpdAnalysis.create(configuration())) {
            if (!analysis.files().addFile(TextFile.forCharSeq(
                    sourceCode, PmdCpdAnalyzer.SUBMISSION, PmdCpdAnalyzer.JAVA_21))) {
                throw new IllegalStateException("CPD could not register the Java source.");
            }
            analysis.setCpdListener(new CPDListener() {
                @Override
                public void addedFile(int fileCount) {
                    PmdCpdAnalyzer.checkCancelled();
                }

                @Override
                public void phaseUpdate(int phase) {
                    PmdCpdAnalyzer.checkCancelled();
                }
            });

            var result = new AtomicReference<PmdCpdOutcome.Stage>();
            analysis.performAnalysis(report -> result.set(toStage(fileName, report)));
            if (result.get() == null) {
                throw new IllegalStateException("CPD did not produce a report.");
            }
            return result.get();
        } catch (IOException exception) {
            throw new IllegalStateException("CPD could not close its resources.", exception);
        }
    }

    private static PmdCpdOutcome.Stage toStage(String fileName, CPDReport report) {
        PmdCpdAnalyzer.checkCancelled();
        var errors = report.getProcessingErrors();
        Throwable failure = errors.isEmpty() ? null : errors.getFirst().getError();
        if (failure instanceof Error error) {
            throw error;
        }
        var findings = report.getMatches().stream()
                .map(match -> toDefect(fileName, match))
                .sorted(Comparator.comparingInt(Defect::lineNumber)
                        .thenComparing(Defect::columnNumber, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(Defect::description))
                .toList();
        return new PmdCpdOutcome.Stage(findings, failure);
    }

    private static Defect toDefect(String fileName, Match match) {
        PmdCpdAnalyzer.checkCancelled();
        var locations = match.getMarkSet().stream()
                .map(Mark::getLocation)
                .sorted(FileLocation.COORDS_COMPARATOR)
                .toList();
        var first = locations.getFirst();
        String ranges = locations.stream().map(CpdDuplicateDetector::formatRange).collect(Collectors.joining(", "));
        String description = "Duplicate code block containing " + match.getTokenCount() + " matching tokens appears "
                + match.getMarkCount() + " times in this file. Occurrences (line:column): " + ranges + ".";
        int column = first.getStartColumn();
        return new Defect(UUID.randomUUID(), "Duplicate code block", DefectType.MAINTAINABILITY, Severity.MEDIUM,
                fileName, first.getStartLine(), column > 0 ? column : null, description, SUGGESTION,
                DetectionEngine.PMD_CPD);
    }

    private static String formatRange(FileLocation location) {
        return formatPosition(location.getStartLine(), location.getStartColumn()) + "-"
                + formatPosition(location.getEndLine(), location.getEndColumn());
    }

    private static String formatPosition(int line, int column) {
        return column > 0 ? line + ":" + column : Integer.toString(line);
    }
}
