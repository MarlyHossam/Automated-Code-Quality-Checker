
package com.codequality.checker.analyzer.compiler;

import com.codequality.checker.analyzer.CodeAnalyzer;
import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DetectionEngine;

import com.sun.source.util.JavacTask;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.StandardLocation;

import org.springframework.stereotype.Component;


@Component
public class JavaCompilerAnalyzer implements CodeAnalyzer {

    @Override
    public DetectionEngine engine() {
        return DetectionEngine.JAVA_COMPILER;
    }

    @Override
    public List<Defect> analyze(String fileName, String sourceCode) {

        // Step 1: Retrieve the Java compiler.
        JavaCompiler compiler =
                ToolProvider.getSystemJavaCompiler();

        // Step 2: Ensure the compiler is available.
        if (compiler == null) {
            throw new IllegalStateException(
                "Java compiler is unavailable. A full JDK is required."
            );
        }

        // Step 3: Create an in-memory Java source file.
        InMemoryJavaSource javaSource =
                new InMemoryJavaSource(fileName, sourceCode);

        // Step 4: Initialize the diagnostic collector.
        DiagnosticCollector<JavaFileObject> diagnostics =
                new DiagnosticCollector<>();

        // Step 5: Configure compiler options.
        List<String> compilerOptions = List.of(
                "--release", "21",
                "-proc:none"
        );

        // Step 6: Create and manage compiler resources.
        try (StandardJavaFileManager fileManager =
                compiler.getStandardFileManager(
                        diagnostics,
                        Locale.ROOT,
                        StandardCharsets.UTF_8
                )) {

            // Step 7: Restrict external lookup locations.
            fileManager.setLocation(
                    StandardLocation.CLASS_PATH,
                    List.of()
            );

            fileManager.setLocation(
                    StandardLocation.SOURCE_PATH,
                    List.of()
            );

            fileManager.setLocation(
                    StandardLocation.MODULE_PATH,
                    List.of()
            );

            fileManager.setLocation(
                    StandardLocation.ANNOTATION_PROCESSOR_PATH,
                    List.of()
            );

            // Step 8: Create the compiler task.
            JavacTask task = (JavacTask) compiler.getTask(
                    null,
                    fileManager,
                    diagnostics,
                    compilerOptions,
                    null,
                    List.of(javaSource)
            );

            // Step 9: Perform syntax analysis.
            task.parse();

            // Step 10: Check for syntax errors.
            boolean hasSyntaxErrors =
                    diagnostics.getDiagnostics()
                            .stream()
                            .anyMatch(diagnostic ->
                                    diagnostic.getKind()
                                            == Diagnostic.Kind.ERROR);

            // Step 11: Perform semantic analysis only
            // when syntax analysis succeeds.
            if (!hasSyntaxErrors) {
                task.analyze();
            }

            // Step 12: Collect compiler errors only.
            List<Diagnostic<? extends JavaFileObject>> errors =
                    diagnostics.getDiagnostics()
                            .stream()
                            .filter(diagnostic ->
                                    diagnostic.getKind()
                                            == Diagnostic.Kind.ERROR)
                            .toList();

            // Convert compiler errors into standardized defects.
            return errors.stream()
                    .map(diagnostic ->
                            CompilerDiagnosticMapper.map(
                                    diagnostic,
                                    fileName,
                                    hasSyntaxErrors
                            ))
                    .toList();

        } catch (IOException e) {
            throw new IllegalStateException(
                    "Failed to analyze Java source code.", e
            );
        }
    }
}
