package com.codequality.checker.analyzer.compiler;

import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.LineMap;
import java.util.Optional;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;

final class CompilerDiagnosticLocationResolver {
    record Location(int line, Integer column) {
    }

    private final InMemoryJavaSource source;
    private final JavaFileObject parsedSource;
    private final LineMap lineMap;
    private final int sourceLength;
    private final long lastLine;

    CompilerDiagnosticLocationResolver(InMemoryJavaSource source, CompilationUnitTree unit) {
        this.source = source;
        parsedSource = unit == null ? null : unit.getSourceFile();
        lineMap = unit == null ? null : unit.getLineMap();
        sourceLength = source.getCharContent(true).length();
        lastLine = lineMap == null ? 0 : lineMap.getLineNumber(sourceLength);
    }

    Optional<Location> resolve(Diagnostic<? extends JavaFileObject> diagnostic) {
        JavaFileObject diagnosticSource = diagnostic.getSource();
        if (diagnosticSource == null || (diagnosticSource != source && diagnosticSource != parsedSource)
                || lineMap == null) {
            return Optional.empty();
        }

        long offset = diagnostic.getPosition();
        long offsetLine = offset >= 0 && offset <= sourceLength ? lineMap.getLineNumber(offset) : Diagnostic.NOPOS;
        long line = diagnostic.getLineNumber();
        boolean recoverLine = !validLine(line);
        if (recoverLine) {
            line = offsetLine;
        }
        if (!validLine(line)) {
            return Optional.empty();
        }

        long column = diagnostic.getColumnNumber();
        long lineEnd = line < lastLine ? lineMap.getStartPosition(line + 1) - 1 : sourceLength;
        long lastColumn = lineMap.getColumnNumber(lineEnd);
        if (recoverLine || column < 1 || column > lastColumn || column > Integer.MAX_VALUE) {
            column = offsetLine == line ? lineMap.getColumnNumber(offset) : Diagnostic.NOPOS;
        }
        Integer resolvedColumn = column >= 1 && column <= lastColumn && column <= Integer.MAX_VALUE
                ? (int) column : null;
        return Optional.of(new Location((int) line, resolvedColumn));
    }

    private boolean validLine(long line) {
        return line >= 1 && line <= lastLine && line <= Integer.MAX_VALUE;
    }
}
