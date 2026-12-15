package com.codequality.checker.analyzer.compiler;

import com.codequality.checker.analyzer.CodeAnalyzer;
import com.codequality.checker.analyzer.EngineAnalysisResult;
import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DetectionEngine;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.Trees;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaFileObject;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;
import org.springframework.stereotype.Component;

@Component
public class JavaCompilerAnalyzer implements CodeAnalyzer {

    @Override
    public DetectionEngine engine() {
        return DetectionEngine.JAVA_COMPILER;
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
        var source = new InMemoryJavaSource(fileName, sourceCode);
        var compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new IllegalStateException("Java compiler is unavailable. A full JDK is required.");
        }

        var diagnostics = new DiagnosticCollector<JavaFileObject>();
        var options = List.of("--release", "21", "-proc:none");

        try (var fileManager = compiler.getStandardFileManager(diagnostics, Locale.ROOT, StandardCharsets.UTF_8)) {
            fileManager.setLocation(StandardLocation.CLASS_PATH, List.of());
            fileManager.setLocation(StandardLocation.SOURCE_PATH, List.of());
            fileManager.setLocation(StandardLocation.MODULE_PATH, List.of());
            fileManager.setLocation(StandardLocation.ANNOTATION_PROCESSOR_PATH, List.of());

            var task = (JavacTask) compiler.getTask(null, fileManager, diagnostics, options, null, List.of(source));
            var units = task.parse().iterator();
            CompilationUnitTree unit = units.hasNext() ? units.next() : null;
            boolean hasSyntaxErrors = diagnostics.getDiagnostics().stream()
                    .anyMatch(diagnostic -> diagnostic.getKind() == Diagnostic.Kind.ERROR);
            if (!hasSyntaxErrors) {
                task.analyze();
            }

            var errors = diagnostics.getDiagnostics().stream()
                    .filter(diagnostic -> diagnostic.getKind() == Diagnostic.Kind.ERROR)
                    .toList();
            if (errors.isEmpty() && unit != null) {
                return new UnsafeTypeConversionScanner(Trees.instance(task), fileName, sourceCode.length()).analyze(unit);
            }
            return buildResult(errors, fileName, hasSyntaxErrors, new CompilerDiagnosticLocationResolver(source, unit));
        } catch (IOException e) {
            throw new IllegalStateException("Failed to analyze Java source code.", e);
        }
    }

    static EngineAnalysisResult buildResult(List<Diagnostic<? extends JavaFileObject>> errors,
                                            String fileName, boolean hasSyntaxErrors,
                                            CompilerDiagnosticLocationResolver resolver) {
        var defects = new ArrayList<Defect>();
        int omitted = 0;
        boolean unresolvedDependencies = false;
        for (var diagnostic : errors) {
            String message = diagnostic.getMessage(Locale.ROOT);
            var classification = CompilerDiagnosticRules.classify(
                    Objects.toString(diagnostic.getCode(), ""), message, hasSyntaxErrors);
            unresolvedDependencies |= classification.name().equals("Unresolved Package")
                    || classification.name().equals("Unresolved Type");

            var location = resolver.resolve(diagnostic);
            if (location.isPresent()) {
                defects.add(CompilerDiagnosticMapper.map(fileName, location.get(), classification, message));
            } else {
                omitted++;
            }
        }

        var notes = new ArrayList<String>();
        if (hasSyntaxErrors) {
            notes.add("Semantic analysis was skipped because of syntax errors.");
        }
        if (omitted > 0) {
            notes.add("Omitted " + omitted + (omitted == 1 ? " diagnostic" : " diagnostics")
                    + " without a recoverable source location.");
        }
        if (unresolvedDependencies) {
            notes.add("Unresolved packages or types may depend on files or libraries unavailable in single-file analysis.");
        }
        return notes.isEmpty() ? EngineAnalysisResult.success(defects)
                : EngineAnalysisResult.partial(defects, String.join(" ", notes));
    }
}
