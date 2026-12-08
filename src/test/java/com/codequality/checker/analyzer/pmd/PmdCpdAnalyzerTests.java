package com.codequality.checker.analyzer.pmd;

import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.DetectionEngine;
import com.codequality.checker.model.Severity;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import net.sourceforge.pmd.lang.ast.ParseException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

class PmdCpdAnalyzerTests {
    private static final String UNUSED_LOCAL_SOURCE = """
            class Example {
                void run() {
                    int spare = 1;
                }
            }
            """;

    private final PmdCpdAnalyzer analyzer = new PmdCpdAnalyzer();

    @Test
    void identifiesTheEngineAndKeepsItDisabledForIntegratedRequests() {
        assertThat(analyzer.engine()).isEqualTo(DetectionEngine.PMD_CPD);
        assertThat(analyzer.isImplemented()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"int spare = 1;", "int spare;", "int spare;\n        spare = 1;"})
    void reportsAnUnusedLocalExactlyOnce(String declarationAndWrites) {
        String source = """
                class Example {
                    void run() {
                        %s
                    }
                }
                """.formatted(declarationAndWrites);

        assertThat(analyzer.analyze("Example.java", source)).singleElement().satisfies(defect -> {
            assertLocationAndClassification(defect, "Example.java", 3, 13);
            assertThat(defect.name()).isEqualTo("Unused local variable");
            assertThat(defect.description()).isEqualTo("Avoid unused local variables such as 'spare'.");
            assertThat(defect.suggestedSolution()).contains("Remove the unused local variable", "side effects");
        });
    }

    @Test
    void reportsAnUnusedPrivateField() {
        String source = """
                class Example {
                    private int staleField = 3;
                }
                """;

        assertThat(analyzer.analyze("Example.java", source)).singleElement().satisfies(defect -> {
            assertLocationAndClassification(defect, "Example.java", 2, 17);
            assertThat(defect.name()).isEqualTo("Unused private field");
            assertThat(defect.description()).isEqualTo("Avoid unused private fields such as 'staleField'.");
            assertThat(defect.suggestedSolution()).contains("Remove the unused private field", "side effects");
        });
    }

    @Test
    void leavesUsedLocalsAndFieldsAlone() {
        String source = """
                class Example {
                    private int total = 2;

                    int value() {
                        int subtotal;
                        subtotal = total;
                        int adjustment = 1;
                        return subtotal + adjustment;
                    }
                }
                """;

        assertThat(analyzer.analyze("Example.java", source)).isEmpty();
    }

    @Test
    void acceptsCleanJava21Source() {
        String source = """
                record Point(int x, int y) {
                    static int sum(Object value) {
                        return switch (value) {
                            case Point(int x, int y) -> x + y;
                            default -> 0;
                        };
                    }
                }
                """;

        assertThat(analyzer.analyze("Point.java", source)).isEmpty();
    }

    @Test
    void reportsEachUnusedDeclarationInItsOwnLocation() {
        String source = """
                class Example {
                    private int staleField;
                    void run() {
                        int first = 1, second = 2;
                    }
                }
                """;

        var defects = analyzer.analyze("Example.java", source);

        assertThat(defects).extracting(Defect::name, Defect::lineNumber, Defect::columnNumber)
                .containsExactlyInAnyOrder(
                        tuple("Unused private field", 2, 17),
                        tuple("Unused local variable", 4, 13),
                        tuple("Unused local variable", 4, 24));
        assertThat(defects).extracting(Defect::id).doesNotHaveDuplicates();
    }

    @Test
    void respectsUnusedLocalNameExemptions() {
        String source = """
                class Example {
                    void run() {
                        int ignoredResult = 1;
                        int unusedResult;
                        int spare = 3;
                    }
                }
                """;

        assertThat(analyzer.analyze("Example.java", source)).singleElement()
                .satisfies(defect -> assertThat(defect.description()).contains("'spare'"));
    }

    @Test
    void respectsPrivateFieldExemptions() {
        String source = """
                class Example {
                    private static final long serialVersionUID = 1L;
                    private static final java.io.ObjectStreamField[] serialPersistentFields = {};
                    @Deprecated
                    private int annotatedField;
                    @SuppressWarnings("unchecked")
                    private int staleField;
                }

                @Deprecated
                class AnnotatedType {
                    private int frameworkField;
                }
                """;

        assertThat(analyzer.analyze("Example.java", source)).singleElement()
                .satisfies(defect -> assertThat(defect.description()).contains("'staleField'"));
    }

    @Test
    void limitsAnalysisToTheTwoEnabledRules() {
        String source = """
                class Example {
                    int nonPrivateField;

                    private int run(int input) {
                        int value = 1;
                        value = 2;
                        return value;
                    }
                }
                """;

        assertThat(analyzer.analyze("Example.java", source)).isEmpty();
    }

    @Test
    void signalsMalformedJavaAsAnalysisFailure() {
        assertThatThrownBy(() -> analyzer.analyze("Broken.java", "class Broken { void run( { }"))
                .isInstanceOf(PmdAnalysisException.class)
                .hasMessage("PMD could not analyze the Java source.")
                .hasCauseInstanceOf(ParseException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Example.JAVA", "Example:?.java"})
    void keepsTheOriginalFilenameRegardlessOfFilesystemConventions(String fileName) {
        assertThat(analyzer.analyze(fileName, UNUSED_LOCAL_SOURCE)).singleElement()
                .satisfies(defect -> assertLocationAndClassification(defect, fileName, 3, 13));
    }

    @Test
    void reportsExactLocationWithCrLfLineEndings() {
        String source = UNUSED_LOCAL_SOURCE.replace("\n", "\r\n");

        assertThat(analyzer.analyze("Example.java", source)).singleElement()
                .satisfies(defect -> assertLocationAndClassification(defect, "Example.java", 3, 13));
    }

    @Test
    void keepsRepeatedRequestsIndependent() {
        var first = analyzer.analyze("Example.java", UNUSED_LOCAL_SOURCE);
        assertThat(analyzer.analyze("Clean.java", "class Clean {}")).isEmpty();
        var next = analyzer.analyze("Example.java", UNUSED_LOCAL_SOURCE);

        assertThat(first).hasSize(1);
        assertThat(next).usingRecursiveFieldByFieldElementComparatorIgnoringFields("id")
                .containsExactlyElementsOf(first);
        assertThat(next.getFirst().id()).isNotEqualTo(first.getFirst().id());
    }

    @Test
    void keepsConcurrentRequestsIndependent() throws Exception {
        var start = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return analyzer.analyze("First.java", UNUSED_LOCAL_SOURCE);
            });
            var second = executor.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return analyzer.analyze("Second.JAVA", "class Second { private int other; }");
            });

            assertThat(first.get(20, TimeUnit.SECONDS)).singleElement().satisfies(defect -> {
                assertLocationAndClassification(defect, "First.java", 3, 13);
                assertThat(defect.description()).contains("'spare'");
            });
            assertThat(second.get(20, TimeUnit.SECONDS)).singleElement().satisfies(defect -> {
                assertLocationAndClassification(defect, "Second.JAVA", 1, 28);
                assertThat(defect.description()).contains("'other'");
            });
        }
    }

    private static void assertLocationAndClassification(
            Defect defect, String fileName, int lineNumber, int columnNumber) {
        assertThat(defect.id()).isNotNull();
        assertThat(defect.engine()).isEqualTo(DetectionEngine.PMD_CPD);
        assertThat(defect.category()).isEqualTo(DefectType.VARIABLE_DATA);
        assertThat(defect.severity()).isEqualTo(Severity.LOW);
        assertThat(defect.fileName()).isEqualTo(fileName);
        assertThat(defect.lineNumber()).isEqualTo(lineNumber);
        assertThat(defect.columnNumber()).isEqualTo(columnNumber);
    }
}
