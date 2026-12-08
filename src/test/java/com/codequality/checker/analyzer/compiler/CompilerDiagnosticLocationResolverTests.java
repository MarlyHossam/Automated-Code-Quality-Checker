package com.codequality.checker.analyzer.compiler;

import com.codequality.checker.analyzer.EngineAnalysisStatus;
import com.sun.source.util.JavacTask;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaFileObject;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static javax.tools.Diagnostic.NOPOS;
import static org.assertj.core.api.Assertions.assertThat;

class CompilerDiagnosticLocationResolverTests {
    @ParameterizedTest
    @ValueSource(strings = {"\n", "\r\n", "\r"})
    void recoversRawSourcePositionsWithTabsAndUnicode(String newline) throws Exception {
        String code = "class Main {" + newline + "\tString s = \"é😀\";" + newline + "}";
        var source = new InMemoryJavaSource("Main.java", code);
        var resolver = resolverFor(source);
        int offset = code.indexOf(';');

        assertThat(resolver.resolve(new Fixture(source, offset, NOPOS, NOPOS)))
                .contains(new CompilerDiagnosticLocationResolver.Location(2, 25));
        assertThat(resolver.resolve(new Fixture(source, offset, 999, 1)))
                .contains(new CompilerDiagnosticLocationResolver.Location(2, 25));
    }

    @Test
    void preservesReportedCoordinatesOrKeepsOnlyTheLineWhenColumnIsUnavailable() throws Exception {
        var source = new InMemoryJavaSource("Main.java", "class Main {}");
        var resolver = resolverFor(source);

        assertThat(resolver.resolve(new Fixture(source, 7, 1, 8)))
                .contains(new CompilerDiagnosticLocationResolver.Location(1, 8));
        assertThat(resolver.resolve(new Fixture(source, 7, 1, 300)))
                .contains(new CompilerDiagnosticLocationResolver.Location(1, 8));
        assertThat(resolver.resolve(new Fixture(source, 7, 1, NOPOS)))
                .contains(new CompilerDiagnosticLocationResolver.Location(1, 8));
        assertThat(resolver.resolve(new Fixture(source, NOPOS, 1, NOPOS)))
                .contains(new CompilerDiagnosticLocationResolver.Location(1, null));
    }

    @Test
    void acceptsEofButRejectsOutOfBoundsOffsetsAndUnrelatedSources() throws Exception {
        String code = "class Main {";
        var source = new InMemoryJavaSource("Main.java", code);
        var sameNameDifferentSource = new InMemoryJavaSource("Main.java", code);
        var resolver = resolverFor(source);

        assertThat(resolver.resolve(new Fixture(source, code.length(), NOPOS, NOPOS)))
                .contains(new CompilerDiagnosticLocationResolver.Location(1, 13));
        assertThat(resolver.resolve(new Fixture(source, code.length() + 1, NOPOS, NOPOS))).isEmpty();
        assertThat(resolver.resolve(new Fixture(source, NOPOS, 999, 1))).isEmpty();
        assertThat(resolver.resolve(new Fixture(null, NOPOS, NOPOS, NOPOS))).isEmpty();
        assertThat(resolver.resolve(new Fixture(sameNameDifferentSource, 0, 1, 1))).isEmpty();
    }

    @Test
    void preservesFindingsOnBothSidesOfAnUnlocatedDiagnostic() throws Exception {
        var source = new InMemoryJavaSource("Main.java", "class Main {}");
        var resolver = resolverFor(source);
        var diagnostics = List.<Diagnostic<? extends JavaFileObject>>of(
                new Fixture(source, 0, 1, 1),
                new Fixture(source, NOPOS, NOPOS, NOPOS),
                new Fixture(source, 7, NOPOS, NOPOS));

        var result = JavaCompilerAnalyzer.buildResult(diagnostics, "Main.java", false, resolver);

        assertThat(result.status()).isEqualTo(EngineAnalysisStatus.PARTIAL);
        assertThat(result.message()).isEqualTo("Omitted 1 diagnostic without a recoverable source location.");
        assertThat(result.defects()).extracting(defect -> defect.columnNumber()).containsExactly(1, 8);
    }

    @Test
    void reportsWhenAllDiagnosticsLackLocations() throws Exception {
        var source = new InMemoryJavaSource("Main.java", "class Main {}");
        var resolver = resolverFor(source);
        var unlocated = new Fixture(source, NOPOS, NOPOS, NOPOS);

        var result = JavaCompilerAnalyzer.buildResult(List.of(unlocated, unlocated), "Main.java", true, resolver);

        assertThat(result.status()).isEqualTo(EngineAnalysisStatus.PARTIAL);
        assertThat(result.defects()).isEmpty();
        assertThat(result.message()).contains("Semantic analysis was skipped", "Omitted 2 diagnostics");
    }

    private static CompilerDiagnosticLocationResolver resolverFor(InMemoryJavaSource source) throws Exception {
        var compiler = ToolProvider.getSystemJavaCompiler();
        var diagnostics = new DiagnosticCollector<JavaFileObject>();
        try (var manager = compiler.getStandardFileManager(null, Locale.ROOT, StandardCharsets.UTF_8)) {
            var task = (JavacTask) compiler.getTask(
                    null, manager, diagnostics, List.of("--release", "21", "-proc:none"), null, List.of(source));
            return new CompilerDiagnosticLocationResolver(source, task.parse().iterator().next());
        }
    }

    private record Fixture(JavaFileObject source, long offset, long line, long column)
            implements Diagnostic<JavaFileObject> {
        @Override public Kind getKind() { return Kind.ERROR; }
        @Override public JavaFileObject getSource() { return source; }
        @Override public long getPosition() { return offset; }
        @Override public long getStartPosition() { return offset; }
        @Override public long getEndPosition() { return offset; }
        @Override public long getLineNumber() { return line; }
        @Override public long getColumnNumber() { return column; }
        @Override public String getCode() { return "compiler.err.expected"; }
        @Override public String getMessage(Locale locale) { return "';' expected"; }
    }
}
