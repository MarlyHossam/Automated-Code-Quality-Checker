package com.codequality.checker.analyzer;

import com.codequality.checker.model.Defect;
import com.sun.source.tree.LineMap;
import com.sun.source.util.JavacTask;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;

public final class MissingSemicolonRecovery {
    private final String source;
    private final List<Long> offsets;
    private final LineMap originalLines;

    private MissingSemicolonRecovery(String source, List<Long> offsets, LineMap originalLines) {
        this.source = source;
        this.offsets = offsets;
        this.originalLines = originalLines;
    }

    public String source() {
        return source;
    }

    public static Optional<MissingSemicolonRecovery> tryRepair(String source) {
        var compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            return Optional.empty();
        }
        var input = new SimpleJavaFileObject(URI.create("string:///LogicRecovery.java"), JavaFileObject.Kind.SOURCE) {
            @Override
            public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                return source;
            }
        };
        var diagnostics = new DiagnosticCollector<JavaFileObject>();
        try (var files = compiler.getStandardFileManager(diagnostics, Locale.ROOT, null)) {
            var task = (JavacTask) compiler.getTask(null, files, diagnostics,
                    List.of("--release", "21", "-proc:none"), null, List.of(input));
            var units = task.parse().iterator();
            if (!units.hasNext()) {
                return Optional.empty();
            }
            var lines = units.next().getLineMap();
            var errors = diagnostics.getDiagnostics().stream()
                    .filter(diagnostic -> diagnostic.getKind() == Diagnostic.Kind.ERROR).toList();
            return fromDiagnostics(source, lines, errors);
        } catch (IOException exception) {
            return Optional.empty();
        }
    }

    public static Optional<MissingSemicolonRecovery> fromDiagnostics(String source, LineMap lines,
            List<Diagnostic<? extends JavaFileObject>> errors) {
        if (lines == null || errors.isEmpty() || errors.stream().anyMatch(error ->
                    !"compiler.err.expected".equals(error.getCode())
                            || !"';' expected".equals(error.getMessage(Locale.ROOT))
                            || error.getPosition() < 0 || error.getPosition() > source.length())) {
            return Optional.empty();
        }
        var offsets = errors.stream().map(Diagnostic::getPosition).distinct().sorted().toList();
        var repaired = new StringBuilder(source);
        for (long offset : offsets.reversed()) {
            repaired.insert((int) offset, ';');
        }
        return Optional.of(new MissingSemicolonRecovery(repaired.toString(), offsets, lines));
    }

    public Defect restoreLocation(Defect defect) {
        if (defect.columnNumber() == null) {
            return defect;
        }
        long lineStart = originalLines.getStartPosition(defect.lineNumber());
        long earlierInsertions = offsets.stream().filter(offset -> offset < lineStart).count();
        long original = originalOffset(lineStart + earlierInsertions + defect.columnNumber() - 1);
        return withColumn(defect, (int) (original - lineStart + 1));
    }

    public Defect restoreCompilerLocation(Defect defect, LineMap repairedLines) {
        if (defect.columnNumber() == null) {
            return defect;
        }
        long offset = repairedLines.getPosition(defect.lineNumber(), defect.columnNumber());
        return withColumn(defect, (int) originalLines.getColumnNumber(originalOffset(offset)));
    }

    private long originalOffset(long repairedOffset) {
        long offset = repairedOffset;
        for (long insertion : offsets) {
            if (insertion >= offset) {
                break;
            }
            offset--;
        }
        return offset;
    }

    private static Defect withColumn(Defect defect, int column) {
        return new Defect(defect.id(), defect.name(), defect.category(), defect.severity(), defect.fileName(),
                defect.lineNumber(), column, defect.description(), defect.suggestedSolution(), defect.engine());
    }
}
