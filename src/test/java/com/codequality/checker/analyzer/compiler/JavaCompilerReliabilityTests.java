package com.codequality.checker.analyzer.compiler;

import com.codequality.checker.analyzer.EngineAnalysisStatus;
import com.codequality.checker.model.Defect;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class JavaCompilerReliabilityTests {
    private final JavaCompilerAnalyzer analyzer = new JavaCompilerAnalyzer();

    @Test
    void reportsSuccessForValidJavaAndCompletedSemanticErrors() {
        var valid = analyzer.analyzeWithStatus("Main.java",
                "import java.util.List; class Main { List<Integer> values = List.of(1); }");
        var errors = analyzer.analyzeWithStatus("Main.java",
                "class Main { int a = missing; int b = \"x\"; }");

        assertThat(valid.status()).isEqualTo(EngineAnalysisStatus.SUCCESS);
        assertThat(valid.defects()).isEmpty();
        assertThat(valid.message()).isNull();
        assertThat(errors.status()).isEqualTo(EngineAnalysisStatus.SUCCESS);
        assertThat(errors.defects()).extracting(Defect::name)
                .containsExactly("Unresolved Variable", "Incompatible Types");
        assertThat(errors.message()).isNull();
    }

    @Test
    void reportsPartialSyntaxCoverageAndKeepsMultipleParserFindings() {
        var result = analyzer.analyzeWithStatus("Main.java",
                "class Main { int a = ; int b = ; int c = missing; }");

        assertThat(result.status()).isEqualTo(EngineAnalysisStatus.PARTIAL);
        assertThat(result.message()).contains("Semantic analysis was skipped");
        assertThat(result.defects()).extracting(Defect::name)
                .containsExactly("Invalid Java Syntax", "Invalid Java Syntax");
    }

    @ParameterizedTest
    @ValueSource(strings = {"\n", "\r\n", "\r"})
    void preservesJavacCoordinatesAcrossLineEndings(String newline) {
        var result = analyzer.analyzeWithStatus("Main.java", "class Main {" + newline + "\tint n = 1" + newline + "}");

        assertThat(result.defects()).singleElement().satisfies(defect -> {
            assertThat(defect.lineNumber()).isEqualTo(2);
            assertThat(defect.columnNumber()).isEqualTo(18);
        });
    }

    @Test
    void preservesJavacCoordinatesForSupplementaryCharactersAndEof() {
        var unicode = analyzer.analyzeWithStatus("Main.java", "class Main { String s = \"😀\"; int n = 1 }");
        var eof = analyzer.analyzeWithStatus("Main.java", "class Main {");
        var eofWithNewline = analyzer.analyzeWithStatus("Main.java", "class Main {\n");

        assertThat(unicode.defects()).singleElement().satisfies(defect -> {
            assertThat(defect.lineNumber()).isEqualTo(1);
            assertThat(defect.columnNumber()).isEqualTo(40);
        });
        for (var result : List.of(eof, eofWithNewline)) {
            assertThat(result.status()).isEqualTo(EngineAnalysisStatus.PARTIAL);
            assertThat(result.defects()).singleElement().satisfies(defect -> {
                assertThat(defect.name()).isEqualTo("Unexpected End of Source");
                assertThat(defect.lineNumber()).isEqualTo(1);
                assertThat(defect.columnNumber()).isEqualTo(13);
            });
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"Main.java", "Main.JAVA", "Main.JaVa", "My File.java", "Café#?%.java"})
    void acceptsValidFilenamesAndPreservesTheSubmittedName(String fileName) {
        var source = new InMemoryJavaSource(fileName, "class Main {}");
        var result = analyzer.analyzeWithStatus(fileName, "class Main { int n = missing; }");

        assertThat(source.toUri().getPath()).endsWith(".java");
        assertThat(source.toUri().getQuery()).isNull();
        assertThat(source.toUri().getFragment()).isNull();
        assertThat(result.defects()).extracting(Defect::fileName).containsExactly(fileName);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", ".java", "Main.txt", "dir/Main.java", "dir\\Main.java", "A\u0000.java", "A\u007f.java"})
    void rejectsInvalidFilenames(String fileName) {
        assertThatIllegalArgumentException().isThrownBy(() -> analyzer.analyze(fileName, "class Main {}"));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" \t\r\n"})
    void rejectsInvalidSource(String sourceCode) {
        assertThatIllegalArgumentException().isThrownBy(() -> analyzer.analyzeWithStatus("Main.java", sourceCode));
    }

    @Test
    void acceptsTheApiSizeLimitsAndRejectsValuesAboveThem() {
        String largestFilename = "A".repeat(250) + ".java";
        String largestSource = "//" + "x".repeat(199_998);
        assertThat(analyzer.analyzeWithStatus(largestFilename, largestSource).status())
                .isEqualTo(EngineAnalysisStatus.SUCCESS);
        assertThatIllegalArgumentException().isThrownBy(() -> analyzer.analyze("A" + largestFilename, "class Main {}"));
        assertThatIllegalArgumentException().isThrownBy(() -> analyzer.analyze("Main.java", largestSource + "x"));
    }

    @Test
    void reportsDependencyLimitationsAndKeepsOtherSemanticFindings() {
        var result = analyzer.analyzeWithStatus("Main.java", """
                import org.springframework.stereotype.Component;
                @Component class Main { int n = "wrong"; }
                """);

        assertThat(result.status()).isEqualTo(EngineAnalysisStatus.PARTIAL);
        assertThat(result.message()).contains("files or libraries unavailable in single-file analysis");
        assertThat(result.defects()).extracting(Defect::name)
                .containsExactly("Unresolved Package", "Unresolved Type", "Incompatible Types");
    }

    @Test
    void doesNotLookUpAJavaFileInTheWorkingDirectory() throws Exception {
        String name = "Neighbor" + UUID.randomUUID().toString().replace("-", "");
        Path neighbor = Path.of(name + ".java");
        Files.writeString(neighbor, "class " + name + " {}", java.nio.file.StandardOpenOption.CREATE_NEW);
        try {
            var result = analyzer.analyzeWithStatus("Main.java", "class Main { " + name + " field; }");

            assertThat(result.status()).isEqualTo(EngineAnalysisStatus.PARTIAL);
            assertThat(result.defects()).extracting(Defect::name).containsExactly("Unresolved Type");
        } finally {
            Files.deleteIfExists(neighbor);
        }
    }

    @Test
    void concurrentCallsDoNotShareFindings() throws Exception {
        try (var executor = Executors.newFixedThreadPool(4)) {
            var jobs = IntStream.range(0, 12).mapToObj(index -> (Callable<List<Defect>>) () ->
                    analyzer.analyze("Example" + index + ".java",
                            "class Example { int n = missing" + index + "; }")).toList();

            var results = executor.invokeAll(jobs);
            for (int index = 0; index < results.size(); index++) {
                int expected = index;
                assertThat(results.get(index).get()).singleElement().satisfies(defect -> {
                    assertThat(defect.fileName()).isEqualTo("Example" + expected + ".java");
                    assertThat(defect.description()).contains("variable missing" + expected + "\n");
                });
            }
        }
    }

    @Test
    void doesNotGenerateOrExecuteTheSubmittedClass() {
        String className = "CompilerProbe" + UUID.randomUUID().toString().replace("-", "");
        String property = "checker.compiler." + className;
        String source = """
                public class %s {
                    static { System.setProperty("%s", "initialized"); }
                    public static void main(String[] args) { System.setProperty("%s", "ran"); }
                }
                """.formatted(className, property, property);

        try {
            var result = analyzer.analyzeWithStatus(className + ".java", source);

            assertThat(result.status()).isEqualTo(EngineAnalysisStatus.SUCCESS);
            assertThat(result.defects()).isEmpty();
            assertThat(System.getProperty(property)).isNull();
            assertThat(Path.of(className + ".class")).doesNotExist();
        } finally {
            System.clearProperty(property);
        }
    }
}
