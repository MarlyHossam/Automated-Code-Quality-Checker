package com.codequality.checker.analyzer.pmd;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.Severity;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import net.sourceforge.pmd.cpd.CpdAnalysis;
import net.sourceforge.pmd.cpd.Match;
import net.sourceforge.pmd.lang.document.TextFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class PmdCpdDuplicationTests {
    private static final String NAME = "Duplicate code block";
    private static final String SUGGESTION = "Extract the repeated implementation into a reusable method "
            + "or appropriate shared component, and replace the duplicated code with calls to it while preserving behavior.";
    private static final String THIRTY = block("accept", 0, "counter + 7");
    private static final String DISCARD = block("discard", 10, "counter + 17");
    private final PmdCpdAnalyzer analyzer = new PmdCpdAnalyzer();

    @Test
    void usesTheApprovedCpdConfiguration() {
        var configuration = CpdDuplicateDetector.configuration();
        assertThat(configuration.getLanguageVersionOfFile("Submission.java")).isEqualTo(PmdCpdAnalyzer.JAVA_21);
        assertThat(configuration.getMinimumTileSize()).isEqualTo(30);
        assertThat(configuration.isIgnoreIdentifiers()).isFalse();
        assertThat(configuration.isIgnoreLiterals()).isFalse();
        assertThat(configuration.isIgnoreAnnotations()).isFalse();
    }

    @Test
    void reportsTwoBlocksSeparatedByUnrelatedStatementsInOneMethod() {
        String source = source("    void run() {\n        counter = 901;\n" + THIRTY
                + "        counter = 902;\n" + THIRTY + "        finish1();\n    }\n");
        assertThat(duplicates("Example.java", source)).singleElement().satisfies(defect ->
                assertDuplicate(defect, "Example.java", 4, 9, 30, 2, "4:9-10:28, 12:9-18:28"));
    }

    @Test
    void reportsOneGroupForThreeOccurrencesInSeparateMethods() {
        assertThat(duplicates("Example.java", repeated(THIRTY, 3))).singleElement().satisfies(defect ->
                assertDuplicate(defect, "Example.java", 4, 9, 30, 3, "4:9-10:28, 15:9-21:28, 26:9-32:28"));
    }

    @Test
    void preservesDistinctGroupsWithTheirOwnLocations() {
        assertThat(duplicates("Example.java", independentGroups()))
                .extracting(Defect::lineNumber, Defect::columnNumber, Defect::description)
                .containsExactly(tuple(4, 9, description(30, 2, "4:9-10:28, 26:9-32:28")),
                        tuple(15, 9, description(30, 2, "15:9-21:30, 37:9-43:30")));
    }

    @Test
    void preservesDistinctGroupsAnchoredOnTheSameLine() {
        assertThat(duplicates("Example.java", independentGroups().replace('\n', ' ')))
                .hasSize(2).allSatisfy(defect -> assertThat(defect.lineNumber()).isEqualTo(1))
                .extracting(Defect::columnNumber).doesNotHaveDuplicates().isSorted();
    }

    @ParameterizedTest
    @CsvSource({"++counter, 29, 27", "counter + 7, 30, 28", "-counter + 7, 31, 29"})
    void usesTheActualCpdTokenBoundary(String expression, int tokens, int endColumn) throws IOException {
        String source = repeated(block("accept", 0, expression), 2);
        assertRawMatchSize(source, tokens);
        var matches = duplicates("Example.java", source);
        if (tokens == 29) {
            assertThat(matches).isEmpty();
        } else {
            assertThat(matches).singleElement().satisfies(defect -> assertDuplicate(defect, "Example.java", 4, 9,
                    tokens, 2, "4:9-10:%d, 15:9-21:%d".formatted(endColumn, endColumn)));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"indentation", "whitespace", "comments"})
    void matchesAcrossFormattingChanges(String change) {
        UnaryOperator<String> reformat = switch (change) {
            case "indentation" -> block -> block.indent(4);
            case "whitespace" -> block -> block.replace("accept(", "accept  ( ").replace(");", " ) ;");
            case "comments" -> block -> block.replace("accept(", "/* different */ accept(").replace(");\n", "); // note\n");
            default -> throw new IllegalArgumentException(change);
        };
        String source = source(method(1, THIRTY) + method(2, reformat.apply(THIRTY)));
        assertThat(duplicates("Example.java", source)).singleElement().satisfies(defect ->
                assertThat(defect.description()).startsWith("Duplicate code block containing 30 matching tokens "
                        + "appears 2 times in this file. Occurrences (line:column): 4:9-10:28, "));
    }

    @Test
    void doesNotNormalizeIdentifiers() {
        assertThat(duplicates("Example.java", source(method(1, THIRTY)
                + method(2, THIRTY.replace("accept", "discard"))))).isEmpty();
    }

    @Test
    void doesNotNormalizeLiterals() {
        assertThat(duplicates("Example.java", source(method(1, THIRTY)
                + method(2, DISCARD.replace("discard", "accept"))))).isEmpty();
    }

    @Test
    void doesNotNormalizeOrdinaryAnnotations() {
        String body = THIRTY.replace("        accept(4);", "        @Deprecated int value = counter;\n        accept(4);");
        String annotations = "    @interface Other {}\n";
        assertThat(duplicates("Example.java", source(method(1, body) + method(2, body) + annotations))).hasSize(1);
        assertThat(duplicates("Example.java", source(method(1, body)
                + method(2, body.replace("@Deprecated", "@Other")) + annotations))).isEmpty();
    }

    @Test
    void honorsCpdCommentSuppression() {
        String hidden = "        // CPD-OFF\n" + THIRTY + "        // CPD-ON\n";
        assertThat(duplicates("Example.java", source(method(1, THIRTY) + method(2, hidden)))).isEmpty();
    }

    @Test
    void honorsLegacyCpdAnnotationDirectivesAndResumesDetection() {
        String source = source(method(1, THIRTY) + "    @SuppressWarnings(\"CPD-START\")\n"
                + method(2, THIRTY) + "    @SuppressWarnings(\"CPD-END\")\n" + method(3, THIRTY));
        assertThat(duplicates("Example.java", source)).singleElement().satisfies(defect ->
                assertDuplicate(defect, "Example.java", 4, 9, 30, 2, "4:9-10:28, 28:9-34:28"));
    }

    @Test
    void ignoresPackageImportsAndSemicolonsInTheJavaTokenStream() throws IOException {
        String preamble = "package samples;\nimport java.util.List;\n";
        String source = preamble + source(method(1, THIRTY) + method(2, THIRTY.replace(";\n", ";;\n")));
        assertRawMatchSize(source, 30);
        assertThat(duplicates("Example.java", source)).singleElement().satisfies(defect ->
                assertDuplicate(defect, "Example.java", 6, 9, 30, 2, "6:9-12:28, 17:9-23:28"));
    }

    @Test
    void usesNativeGroupingForOverlappingAndNestedRepetitions() {
        String source = source(method(1, "        counter++;\n".repeat(40)));
        var findings = duplicates("Example.java", source);
        assertThat(findings).isNotEmpty();
        assertThat(findings).extracting(Defect::description).doesNotHaveDuplicates();
        assertThat(duplicates("Example.java", source)).usingRecursiveFieldByFieldElementComparatorIgnoringFields("id")
                .containsExactlyElementsOf(findings);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Example.JAVA", "Example:?.java"})
    void retainsSubmittedFilenameAndCrlfLocations(String fileName) {
        assertThat(duplicates(fileName, repeated(THIRTY, 2).replace("\n", "\r\n")))
                .singleElement().satisfies(defect ->
                        assertDuplicate(defect, fileName, 4, 9, 30, 2, "4:9-10:28, 15:9-21:28"));
    }

    @Test
    void analyzesUnicodeIdentifiersLiteralsAndJavaTextBlocks() {
        String body = "        String caf\u00e9 = \"\u2615\";\n"
                + "        String note = \"\"\"\n            caf\u00e9\n            \"\"\";\n" + THIRTY;
        var outcome = analyzer.analyzeStages("Example.java", repeated(body, 2));
        assertThat(outcome.completed()).isTrue();
        assertThat(outcome.cpd().findings()).singleElement().satisfies(defect ->
                assertThat(defect.description()).startsWith("Duplicate code block containing 38 matching tokens"));
    }

    @Test
    void analyzesJava21RecordPatternsInSwitch() {
        String body = """
                        switch (input) {
                            case Point(int x, int y) when x > 0 -> accept(x + y);
                            case Point(int x, int y) -> accept(x - y);
                            default -> accept(0);
                        }
                """;
        String source = source(method(1, body).replace("run1()", "run1(Object input)")
                + method(2, body).replace("run2()", "run2(Object input)") + "    record Point(int x, int y) {}\n");
        var outcome = analyzer.analyzeStages("Example.java", source);
        assertThat(outcome.completed()).isTrue();
        assertThat(outcome.cpd().findings()).singleElement().satisfies(defect ->
                assertThat(defect.description()).contains("matching tokens appears 2 times"));
    }

    @Test
    void isolatesRepeatedAndSeparateSubmissions() {
        var first = duplicates("First.java", repeated(THIRTY, 2));
        assertThat(first).hasSize(1);
        for (int request = 0; request < 2; request++) {
            assertThat(duplicates("Clean.java", "class Clean {}")).isEmpty();
            assertThat(duplicates("One.java", source(method(1, THIRTY)))).isEmpty();
            assertThat(duplicates("Two.java", source(method(2, THIRTY)))).isEmpty();
        }
        var second = duplicates("First.java", repeated(THIRTY, 2));
        assertThat(second).usingRecursiveFieldByFieldElementComparatorIgnoringFields("id").containsExactlyElementsOf(first);
        assertThat(second.getFirst().id()).isNotEqualTo(first.getFirst().id());
    }

    @Test
    void isolatesConcurrentCpdAndCombinedRequestsOnTheSameAnalyzer() throws Exception {
        var start = new CyclicBarrier(3);
        try (var executor = Executors.newFixedThreadPool(3)) {
            var first = executor.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return duplicates("First.JAVA", repeated(THIRTY, 3));
            });
            var second = executor.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return analyzer.analyze("Second:?.java", independentGroups());
            });
            var third = executor.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return analyzer.analyze("Clean.java", "class Clean {}");
            });
            assertThat(first.get(20, TimeUnit.SECONDS)).singleElement().satisfies(defect ->
                    assertDuplicate(defect, "First.JAVA", 4, 9, 30, 3, "4:9-10:28, 15:9-21:28, 26:9-32:28"));
            assertThat(second.get(20, TimeUnit.SECONDS)).hasSize(2)
                    .allSatisfy(defect -> assertThat(defect.fileName()).isEqualTo("Second:?.java"));
            assertThat(third.get(20, TimeUnit.SECONDS)).isEmpty();
        }
    }

    @Test
    void analyzesLargerValidInputWithoutRetainingItsTokens() {
        StringBuilder source = new StringBuilder("class Large {\n");
        for (int method = 0; method < 500; method++) {
            source.append("    int run").append(method).append("(int input) { return input + ")
                    .append(method).append("; }\n");
        }
        source.append("}\n");
        assertThat(analyzer.analyze("Large.java", source.toString())).isEmpty();
        assertThat(duplicates("Example.java", repeated(THIRTY, 2))).hasSize(1);
    }

    private List<Defect> duplicates(String fileName, String source) {
        var cpd = analyzer.analyzeCpd(fileName, source);
        assertThat(cpd.failure()).isNull();
        return cpd.findings();
    }

    private static void assertRawMatchSize(String source, int tokenCount) throws IOException {
        var diagnosticConfiguration = CpdDuplicateDetector.configuration();
        diagnosticConfiguration.setMinimumTileSize(25);
        try (var cpd = CpdAnalysis.create(diagnosticConfiguration)) {
            assertThat(cpd.files().addFile(TextFile.forCharSeq(
                    source, PmdCpdAnalyzer.SUBMISSION, PmdCpdAnalyzer.JAVA_21))).isTrue();
            cpd.performAnalysis(report -> {
                assertThat(report.getProcessingErrors()).isEmpty();
                assertThat(report.getMatches()).extracting(Match::getTokenCount).containsExactly(tokenCount);
            });
        }
    }

    static String description(int tokens, int occurrences, String ranges) {
        return "Duplicate code block containing %d matching tokens appears %d times in this file. Occurrences (line:column): %s."
                .formatted(tokens, occurrences, ranges);
    }

    private static void assertDuplicate(Defect defect, String fileName, int line, int column, int tokens,
                                        int occurrences, String ranges) {
        assertThat(defect.id()).isNotNull();
        assertThat(defect.name()).isEqualTo(NAME);
        assertThat(defect.category()).isEqualTo(DefectType.MAINTAINABILITY);
        assertThat(defect.severity()).isEqualTo(Severity.MEDIUM);
        assertThat(defect.engine()).isNull();
        assertThat(defect.fileName()).isEqualTo(fileName);
        assertThat(defect.lineNumber()).isEqualTo(line);
        assertThat(defect.columnNumber()).isEqualTo(column);
        assertThat(defect.description()).isEqualTo(description(tokens, occurrences, ranges));
        assertThat(defect.suggestedSolution()).isEqualTo(SUGGESTION);
    }

    static String block(String call, int offset, String expression) {
        return IntStream.rangeClosed(1, 6)
                .mapToObj(value -> "        " + call + "(" + (value + offset) + ");\n")
                .collect(Collectors.joining()) + "        " + call + "(" + expression + ");\n";
    }

    static String repeated(String body, int occurrences) {
        return source(IntStream.rangeClosed(1, occurrences)
                .mapToObj(index -> method(index, body)).collect(Collectors.joining()));
    }

    static String independentGroups() {
        return source(method(1, THIRTY) + method(2, DISCARD) + method(3, THIRTY) + method(4, DISCARD));
    }

    private static String method(int index, String body) {
        return "    void run" + index + "() {\n        counter = " + (900 + index) + ";\n"
                + body + "        finish" + index + "();\n    }\n";
    }

    private static String source(String methods) {
        return "class Example {\n" + methods + """
                    int counter;
                    void accept(int value) {}
                    void discard(int value) {}
                    void finish1() {}
                    void finish2() {}
                    void finish3() {}
                    void finish4() {}
                }
                """;
    }
}
