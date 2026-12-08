package com.codequality.checker.analyzer.pmd;

import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.DetectionEngine;
import com.codequality.checker.model.Severity;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import net.sourceforge.pmd.lang.ast.ParseException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.params.provider.Arguments.arguments;

class PmdCpdAnalyzerTests {
    private static final String EMPTY_BRANCH = "Empty conditional branch";
    private static final String EMPTY_IF = "Empty if statement";
    private static final String EMPTY_ELSE = "Empty else statement";
    private static final String NESTED_IF = "Excessive nested conditional statements";
    private static final String LONG_METHOD = "Long method";
    private static final String EXCESSIVE_PARAMETERS = "Excessive method parameters";
    private static final String UNUSED_LOCAL_SOURCE = """
            class Example {
                void run() {
                    int spare = 1;
                }
            }
            """;
    private static final String MIXED_RULE_SOURCE = """
            class Example {
                private int staleField = 3;
                void check(boolean flag) {
                    int spare = 1;
                    if (flag) {}
                }
            }
            """;
    private static final String ALL_PHASES_SOURCE = """
            class Example {
                private int staleField = 3;
                void Check(int first, int second, int third, int fourth, int fifth, int sixth, int seventh) {
                    int BadLocal = 1;
                    if (first > 0) {
                        if (second > 0) {
                            if (third > 0) {}
                        }
                    }
                    %s
                }
            }
            """.formatted("System.out.println(first); ".repeat(55).stripTrailing());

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
    void excludesDeadStoresUnusedParametersAndNonPrivateFields() {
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

    @ParameterizedTest(name = "{0}")
    @MethodSource("singleEmptyBranchBodies")
    void reportsExactlyOneEmptyConditionalBranch(
            String scenario, String body, int line, int column, String description) {
        assertThat(analyzer.analyze("Example.java", sourceWithMethodBody(body)))
                .singleElement().satisfies(defect -> {
                    assertEmptyBranchDetails(defect, "Example.java");
                    assertThat(defect.lineNumber()).isEqualTo(line);
                    assertThat(defect.columnNumber()).isEqualTo(column);
                    assertThat(defect.description()).isEqualTo(description);
                });
    }

    private static Stream<Arguments> singleEmptyBranchBodies() {
        return Stream.of(
                arguments("Empty if block", """
                        if (flag) {
                        }
                        """, 3, 9, EMPTY_IF),
                arguments("Empty else block", """
                        if (flag) {
                            System.out.println("Yes");
                        } else {
                        }
                        """, 5, 16, EMPTY_ELSE),
                arguments("Empty if block with a nonempty else body", """
                        if (flag) {
                        } else {
                            System.out.println("No");
                        }
                        """, 3, 9, EMPTY_IF),
                arguments("Bare semicolon as the if body", "if (flag);", 3, 9, EMPTY_IF),
                arguments("Bare semicolon as the else body", """
                        if (flag) {
                            System.out.println("Yes");
                        } else;
                        """, 5, 15, EMPTY_ELSE),
                arguments("Comment-only if block", """
                        if (flag) {
                            // TODO: implement
                        }
                        """, 3, 9, EMPTY_IF),
                arguments("Comment-only else block", """
                        if (flag) {
                            System.out.println("Yes");
                        } else {
                            /* TODO: implement */
                        }
                        """, 5, 16, EMPTY_ELSE),
                arguments("Nested empty if block", """
                        if (flag) {
                            if (other) {
                            }
                        }
                        """, 4, 13, EMPTY_IF),
                arguments("Literal condition yields only the empty-branch finding",
                        "if (false) {}", 3, 9, EMPTY_IF));
    }

    @Test
    void reportsBothEmptyBodiesOfTheSameConditional() {
        String source = sourceWithMethodBody("""
                if (flag) {
                } else {
                }
                """);

        var defects = analyzer.analyze("Example.java", source);

        assertThat(defects).allSatisfy(defect -> assertEmptyBranchDetails(defect, "Example.java"))
                .extracting(Defect::description, Defect::lineNumber, Defect::columnNumber)
                .containsExactly(tuple(EMPTY_IF, 3, 9), tuple(EMPTY_ELSE, 4, 16));
        assertThat(defects).extracting(Defect::id).doesNotHaveDuplicates();
    }

    @Test
    void reportsOnlyEmptyBodiesInAnElseIfChain() {
        String source = sourceWithMethodBody("""
                if (flag) {
                    System.out.println("First");
                } else if (other) {
                } else {
                }
                """);

        assertThat(analyzer.analyze("Example.java", source))
                .allSatisfy(defect -> assertEmptyBranchDetails(defect, "Example.java"))
                .extracting(Defect::description, Defect::lineNumber, Defect::columnNumber)
                .containsExactly(tuple(EMPTY_IF, 5, 16), tuple(EMPTY_ELSE, 6, 16));
    }

    @Test
    void reportsOneFindingPerEmptyBodyAcrossSeparateConditionals() {
        String source = sourceWithMethodBody("""
                if (flag) {}
                if (other) {
                    System.out.println("Second");
                } else {}
                """);

        assertThat(analyzer.analyze("Example.java", source))
                .allSatisfy(defect -> assertEmptyBranchDetails(defect, "Example.java"))
                .extracting(Defect::description, Defect::lineNumber, Defect::columnNumber)
                .containsExactly(tuple(EMPTY_IF, 3, 9), tuple(EMPTY_ELSE, 6, 16));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "if (flag) { System.out.println(1); }",
        "if (flag) { System.out.println(1); } else { System.out.println(2); }",
        """
        if (flag) { System.out.println(1); }
        else if (other) { System.out.println(2); }
        else { System.out.println(3); }
        """,
        "if (flag) System.out.println(1); else System.out.println(2);"
    })
    void doesNotFlagNonemptyConditionalBodies(String body) {
        assertThat(analyzer.analyze("Example.java", sourceWithMethodBody(body)))
                .extracting(Defect::name).doesNotContain(EMPTY_BRANCH);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "while (flag) {}",
        "for (; flag; ) {}",
        "do {} while (flag);",
        "switch (flag ? 1 : 0) {}",
        "switch (flag ? 1 : 0) { case 1: }",
        "try { System.out.println(1); } catch (RuntimeException error) {}",
        "try { System.out.println(1); } finally {}",
        "{}",
        "synchronized (this) {}"
    })
    void excludesEmptyStatementsAndBlocksOutsideConditionals(String body) {
        assertThat(analyzer.analyze("Example.java", sourceWithMethodBody(body)))
                .extracting(Defect::name).doesNotContain(EMPTY_BRANCH);
    }

    @ParameterizedTest
    @ValueSource(strings = {"class Example { void run() {} }", "class Example { Example() {} }"})
    void excludesEmptyMethodsAndConstructors(String source) {
        assertThat(analyzer.analyze("Example.java", source))
                .extracting(Defect::name).doesNotContain(EMPTY_BRANCH);
    }

    @Test
    void reportsBothRuleFamiliesWithOriginalFilenameAndCrLfLocations() {
        var defects = analyzer.analyze("Example.JAVA", MIXED_RULE_SOURCE.replace("\n", "\r\n"));

        assertThat(defects).extracting(Defect::name, Defect::lineNumber, Defect::columnNumber)
                .containsExactly(tuple("Unused private field", 2, 17), tuple("Unused local variable", 4, 13),
                        tuple(EMPTY_BRANCH, 5, 9));
        assertLocationAndClassification(defects.get(0), "Example.JAVA", 2, 17);
        assertLocationAndClassification(defects.get(1), "Example.JAVA", 4, 13);
        assertEmptyBranchDetails(defects.get(2), "Example.JAVA");
        assertThat(defects.get(2).description()).isEqualTo(EMPTY_IF);
        assertThat(defects).extracting(Defect::id).doesNotHaveDuplicates();
    }

    @Test
    void failsAnalysisOfMalformedJavaEvenIfItContainsAnEmptyBranch() {
        String source = """
                class Broken {
                    void run(boolean flag) {
                        if (flag) {}
                        int =
                    }
                }
                """;

        assertThatThrownBy(() -> analyzer.analyze("Broken.java", source))
                .isInstanceOf(PmdAnalysisException.class)
                .hasMessage("PMD could not analyze the Java source.")
                .hasCauseInstanceOf(ParseException.class);
    }

    @Test
    void keepsRepeatedMixedRuleRequestsIndependent() {
        var first = analyzer.analyze("Example.java", MIXED_RULE_SOURCE);
        assertThat(analyzer.analyze("Clean.java", sourceWithMethodBody("while (flag) {}"))).isEmpty();
        var next = analyzer.analyze("Example.java", MIXED_RULE_SOURCE);

        assertThat(first).hasSize(3);
        assertThat(next).usingRecursiveFieldByFieldElementComparatorIgnoringFields("id")
                .containsExactlyElementsOf(first);
        assertThat(next).extracting(Defect::id)
                .doesNotContainAnyElementsOf(first.stream().map(Defect::id).toList());
    }

    @Test
    void keepsConcurrentRequestsWithDifferentRuleFindingsIndependent() throws Exception {
        var start = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var mixed = executor.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return analyzer.analyze("Mixed.java", MIXED_RULE_SOURCE);
            });
            var branches = executor.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return analyzer.analyze("Branches.JAVA", sourceWithMethodBody("if (flag) {} else {}"));
            });

            assertThat(mixed.get(20, TimeUnit.SECONDS))
                    .allSatisfy(defect -> assertThat(defect.fileName()).isEqualTo("Mixed.java"))
                    .extracting(Defect::name, Defect::category)
                    .containsExactly(tuple("Unused private field", DefectType.VARIABLE_DATA),
                            tuple("Unused local variable", DefectType.VARIABLE_DATA),
                            tuple(EMPTY_BRANCH, DefectType.LOGIC));
            assertThat(branches.get(20, TimeUnit.SECONDS))
                    .allSatisfy(defect -> assertEmptyBranchDetails(defect, "Branches.JAVA"))
                    .extracting(Defect::description)
                    .containsExactly(EMPTY_IF, EMPTY_ELSE);
        }
    }

    @Test
    void reportsNamingViolationsForEverySupportedDeclarationKind() {
        String source = """
                class bad_name<value> {
                    int BadField;
                    static final int lowerCase = 1;
                    int BadMethod(int BadArg) {
                        int BadLocal = BadArg;
                        return BadLocal + BadField + lowerCase;
                    }
                }
                """;

        var defects = analyzer.analyze("Names.java", source);

        assertThat(defects).allSatisfy(defect -> assertMaintainability(defect, "Names.java", Severity.LOW))
                .extracting(Defect::name, Defect::lineNumber, Defect::columnNumber)
                .containsExactly(tuple("Poor type naming convention", 1, 1),
                        tuple("Poor type parameter naming convention", 1, 16),
                        tuple("Poor field naming convention", 2, 9),
                        tuple("Poor field naming convention", 3, 22),
                        tuple("Poor method naming convention", 4, 9),
                        tuple("Poor parameter naming convention", 4, 23),
                        tuple("Poor local variable naming convention", 5, 13));
        assertThat(defects).extracting(Defect::description)
                .anySatisfy(description -> assertThat(description).contains("'lowerCase'", "[A-Z][A-Z_0-9]*"));
        assertThat(defects).extracting(Defect::suggestedSolution)
                .anySatisfy(solution -> assertThat(solution).contains("UPPER_CASE", "Update field references"));
    }

    @Test
    void acceptsApprovedNamesWithAcronymsUnderscoresInConstantsAndNumericSuffixes() {
        String source = """
                class HTTPClient2<T> {
                    int response2;
                    static final int HTTP_OK_2 = 200;
                    int parseURL2(int status2) {
                        int code2 = status2;
                        return code2 + response2 + HTTP_OK_2;
                    }
                }
                """;

        assertThat(analyzer.analyze("HTTPClient2.java", source)).isEmpty();
    }

    @Test
    void appliesPmdsAsciiNamingPatternsToLegalUnicodeIdentifiers() {
        String source = "class \u00c9chantillon { int calculate() { int na\u00efve = 1; return na\u00efve; } }";

        assertThat(analyzer.analyze("Example.java", source))
                .extracting(Defect::name, Defect::lineNumber, Defect::columnNumber)
                .containsExactly(tuple("Poor type naming convention", 1, 1),
                        tuple("Poor local variable naming convention", 1, 43));
    }

    @Test
    void keepsPmdsOverrideNamingException() {
        String source = """
                interface Legacy { /** Invokes the legacy operation. */ void LegacyCall(); }
                class Adapter implements Legacy {
                    @Override public void LegacyCall() {}
                }
                """;

        assertThat(analyzer.analyze("Adapter.java", source)).singleElement().satisfies(defect -> {
            assertMaintainability(defect, "Adapter.java", Severity.LOW);
            assertThat(defect.name()).isEqualTo("Poor method naming convention");
            assertThat(defect.lineNumber()).isEqualTo(1);
            assertThat(defect.description()).contains("'LegacyCall'");
        });
    }

    @Test
    void acceptsRecognizedJUnitMethodsAndSerializationFields() {
        String source = """
                class LegacyTests extends junit.framework.TestCase {
                    /** Checks the legacy entry point. */
                    public void test1() {}
                }
                class BehaviourTests {
                    @org.junit.jupiter.api.Test void checksValue2() {}
                }
                class Persistence {
                    private static final long serialVersionUID = 1L;
                    private static final java.io.ObjectStreamField[] serialPersistentFields = {};
                }
                """;

        assertThat(analyzer.analyze("Examples.java", source)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"1, 0", "2, 0", "3, 1", "4, 1"})
    void reportsTheFirstConditionalAtTheInclusiveDepthThreshold(int depth, int expectedCount) {
        var defects = analyzer.analyze("Example.java", sourceWithMethodBody(nestedIfs(depth)));

        assertThat(defects).hasSize(expectedCount).allSatisfy(defect -> {
            assertMaintainability(defect, "Example.java", Severity.MEDIUM);
            assertThat(defect.name()).isEqualTo(NESTED_IF);
            assertThat(defect.lineNumber()).isEqualTo(5);
            assertThat(defect.columnNumber()).isEqualTo(17);
            assertThat(defect.description()).isEqualTo("This conditional reaches 3 nested if levels.");
            assertThat(defect.suggestedSolution()).contains("guard clauses", "preserves behavior");
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {
        """
        if (flag) System.out.println(1);
        if (other) System.out.println(2);
        if (flag) System.out.println(3);
        """,
        """
        if (flag) System.out.println(1);
        else if (other) System.out.println(2);
        else if (flag) System.out.println(3);
        else System.out.println(4);
        """,
        """
        while (flag) {
            while (other) {
                if (flag) return;
            }
        }
        """
    })
    void excludesSequentialIfsFlatElseIfChainsAndLoopDepth(String body) {
        assertThat(analyzer.analyze("Example.java", sourceWithMethodBody(body))).isEmpty();
    }

    @Test
    void countsIfsInAnExplicitElseBody() {
        String source = sourceWithMethodBody("""
                if (flag) {
                    System.out.println(flag);
                } else {
                    if (other) {
                        if (flag) System.out.println(other);
                    }
                }
                """);

        assertThat(analyzer.analyze("Example.java", source))
                .extracting(Defect::name, Defect::lineNumber, Defect::columnNumber)
                .containsExactly(tuple(NESTED_IF, 7, 17));
    }

    @Test
    void reportsIndependentNestedPathsOnceEach() {
        String source = sourceWithMethodBody(nestedIfs(3) + "\n" + nestedIfs(4));

        assertThat(analyzer.analyze("Example.java", source))
                .extracting(Defect::name, Defect::lineNumber, Defect::columnNumber)
                .containsExactly(tuple(NESTED_IF, 5, 17), tuple(NESTED_IF, 12, 17));
    }

    @ParameterizedTest
    @CsvSource({"59, 0", "60, 1", "61, 1"})
    void appliesTheInclusiveNcssThreshold(int ncss, int expectedCount) {
        String source = countingMethod("total++;\n".repeat(ncss - 3));

        var defects = analyzer.analyzePmd("Counts.java", source);

        assertThat(defects).hasSize(expectedCount).allSatisfy(defect -> {
            assertMaintainability(defect, "Counts.java", Severity.MEDIUM);
            assertThat(defect.name()).isEqualTo(LONG_METHOD);
            assertThat(defect.lineNumber()).isEqualTo(2);
            assertThat(defect.columnNumber()).isEqualTo(9);
            assertThat(defect.description()).isEqualTo("The method 'read()' has " + ncss + " NCSS (threshold 60).");
            assertThat(defect.suggestedSolution()).contains("Split the method", "cohesive");
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"total++; ", "total =\n    total + 1;\n"})
    void countsStatementsIndependentlyOfPhysicalLines(String statement) {
        assertThat(analyzer.analyzePmd("Counts.java", countingMethod(statement.repeat(57))))
                .extracting(Defect::name, Defect::description)
                .containsExactly(tuple(LONG_METHOD, "The method 'read()' has 60 NCSS (threshold 60)."));
    }

    @ParameterizedTest
    @ValueSource(strings = {"// Explain the calculation.\n", "\n"})
    void ignoresCommentsAndBlankLinesWhenMeasuringNcss(String padding) {
        String source = countingMethod(padding.repeat(90) + "total++;\n".repeat(56));

        assertThat(analyzer.analyzePmd("Counts.java", source)).isEmpty();
    }

    @Test
    void countsACombinedLocalDeclarationAsOneNcss() {
        String source = """
                class Counts {
                    int read() {
                        int total = 0, initial = 1;
                        %s
                        return total + initial;
                    }
                }
                """.formatted("total++; ".repeat(57).stripTrailing());

        assertThat(analyzer.analyzePmd("Counts.java", source))
                .extracting(Defect::name, Defect::description)
                .containsExactly(tuple(LONG_METHOD, "The method 'read()' has 60 NCSS (threshold 60)."));
    }

    @Test
    void excludesClassAndConstructorNcss() {
        String shortMethods = IntStream.range(0, 760)
                .mapToObj(number -> "    int read" + number + "() { return " + number + "; }\n")
                .collect(Collectors.joining());
        String source = """
                class Counts {
                    Counts() {
                        %s
                    }
                %s
                }
                """.formatted("System.out.println(1); ".repeat(65).stripTrailing(), shortMethods.stripTrailing());

        assertThat(analyzer.analyzePmd("Counts.java", source)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"0, 0", "6, 0", "7, 1", "8, 1"})
    void reportsFormalParameterCountsAboveSix(int count, int expectedCount) {
        String source = """
                class Example {
                    void run(%s) {}
                }
                """.formatted(formalParameters(count));

        assertThat(analyzer.analyze("Example.java", source)).hasSize(expectedCount).allSatisfy(defect -> {
            assertMaintainability(defect, "Example.java", Severity.MEDIUM);
            assertThat(defect.name()).isEqualTo(EXCESSIVE_PARAMETERS);
            assertThat(defect.lineNumber()).isEqualTo(2);
            assertThat(defect.columnNumber()).isEqualTo(13);
            assertThat(defect.description()).isEqualTo("This declaration has " + count + " formal parameters (maximum 6).");
            assertThat(defect.suggestedSolution()).contains("Group related values", "reduce the number of parameters");
        });
    }

    @Test
    void countsVarargsAsOneParameterForStaticAndInstanceOverloads() {
        String source = """
                class Example {
                    static void run(int a, int b, int c, int d, int e, int... rest) {}
                    static void run(int a, int b, int c, int d, int e, int f, int... rest) {}
                    void run(int a, int b, int c, int d, int e, int f, long... rest) {}
                    void call() {
                        run(1, 2, 3, 4, 5, new int[] {6, 7, 8, 9});
                    }
                }
                """;

        assertThat(analyzer.analyze("Example.java", source))
                .extracting(Defect::name, Defect::lineNumber, Defect::description)
                .containsExactly(
                        tuple(EXCESSIVE_PARAMETERS, 3, "This declaration has 7 formal parameters (maximum 6)."),
                        tuple(EXCESSIVE_PARAMETERS, 4, "This declaration has 7 formal parameters (maximum 6)."));
    }

    @Test
    void excludesInvocationArgumentsAndImplicitCompactConstructorParameters() {
        String source = """
                record Example(int a, int b, int c, int d, int e, int f, int g) {
                    Example {}
                    static void submit(int... values) {}
                    void call() {
                        submit(1, 2, 3, 4, 5, 6, 7, 8);
                    }
                }
                """;

        assertThat(analyzer.analyze("Example.java", source)).isEmpty();
    }

    @Test
    void retainsPmdsPrivateConstructorExemptionForParameterCounts() {
        String source = """
                class Example {
                    /**
                     * Creates an example with seven inputs.
                     * @param value0 First value
                     * @param value1 Second value
                     * @param value2 Third value
                     * @param value3 Fourth value
                     * @param value4 Fifth value
                     * @param value5 Sixth value
                     * @param value6 Seventh value
                     */
                    public Example(%s) {}
                    private Example(%s) {}
                }
                """.formatted(formalParameters(7), formalParameters(8));

        assertThat(analyzer.analyze("Example.java", source))
                .extracting(Defect::name, Defect::lineNumber, Defect::description)
                .containsExactly(tuple(EXCESSIVE_PARAMETERS, 12, "This declaration has 7 formal parameters (maximum 6)."));
    }

    @Test
    void reportsAllEnabledFamiliesWithoutMergingDifferentFindingsAtTheSameLocation() {
        var defects = analyzer.analyzePmd("Both.JAVA", ALL_PHASES_SOURCE.replace("\n", "\r\n"));

        assertThat(defects).allSatisfy(defect -> {
            assertThat(defect.fileName()).isEqualTo("Both.JAVA");
            assertThat(defect.engine()).isEqualTo(DetectionEngine.PMD_CPD);
            assertThat(defect.description()).isNotBlank();
            assertThat(defect.suggestedSolution()).isNotBlank();
        }).extracting(Defect::name, Defect::category, Defect::severity, Defect::lineNumber, Defect::columnNumber)
                .containsExactlyInAnyOrder(
                        tuple("Unused private field", DefectType.VARIABLE_DATA, Severity.LOW, 2, 17),
                        tuple("Poor method naming convention", DefectType.MAINTAINABILITY, Severity.LOW, 3, 10),
                        tuple(LONG_METHOD, DefectType.MAINTAINABILITY, Severity.MEDIUM, 3, 10),
                        tuple(EXCESSIVE_PARAMETERS, DefectType.MAINTAINABILITY, Severity.MEDIUM, 3, 15),
                        tuple("Unused local variable", DefectType.VARIABLE_DATA, Severity.LOW, 4, 13),
                        tuple("Poor local variable naming convention", DefectType.MAINTAINABILITY, Severity.LOW, 4, 13),
                        tuple(EMPTY_BRANCH, DefectType.LOGIC, Severity.MEDIUM, 7, 17),
                        tuple(NESTED_IF, DefectType.MAINTAINABILITY, Severity.MEDIUM, 7, 17));
        assertThat(defects).extracting(Defect::id).doesNotContainNull().doesNotHaveDuplicates();
    }

    @Test
    void keepsMaintainabilityFindingsIndependentOnRepeatedAnalysis() {
        var first = analyzer.analyzePmd("Both.JAVA", ALL_PHASES_SOURCE);
        assertThat(analyzer.analyzePmd("Clean.java", "class Clean {}")).isEmpty();
        var next = analyzer.analyzePmd("Both.JAVA", ALL_PHASES_SOURCE);

        assertThat(first).hasSize(8);
        assertThat(next).usingRecursiveFieldByFieldElementComparatorIgnoringFields("id")
                .containsExactlyElementsOf(first);
    }

    @Test
    void keepsMaintainabilityFindingsIndependentOnConcurrentAnalysis() throws Exception {
        var start = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var mixed = executor.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return analyzer.analyzePmd("Both.JAVA", ALL_PHASES_SOURCE);
            });
            var nesting = executor.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return analyzer.analyzePmd("Nested.java", sourceWithMethodBody(nestedIfs(3)));
            });

            assertThat(mixed.get(20, TimeUnit.SECONDS)).hasSize(8)
                    .allSatisfy(defect -> assertThat(defect.fileName()).isEqualTo("Both.JAVA"));
            assertThat(nesting.get(20, TimeUnit.SECONDS)).singleElement().satisfies(defect -> {
                assertMaintainability(defect, "Nested.java", Severity.MEDIUM);
                assertThat(defect.name()).isEqualTo(NESTED_IF);
                assertThat(defect.lineNumber()).isEqualTo(5);
            });
        }
    }

    @Test
    void signalsMalformedSourceWithPotentialMaintainabilityFindings() {
        String source = "class broken_name { void BadMethod() { int = } }";

        assertThatThrownBy(() -> analyzer.analyze("Broken.java", source))
                .isInstanceOf(PmdAnalysisException.class)
                .hasMessage("PMD could not analyze the Java source.")
                .hasCauseInstanceOf(ParseException.class);
    }

    private static String nestedIfs(int depth) {
        var body = new StringBuilder();
        for (int level = 0; level < depth; level++) {
            body.append("    ".repeat(level)).append("if (flag) {\n");
        }
        body.append("    ".repeat(depth)).append("System.out.println(flag);");
        for (int level = depth - 1; level >= 0; level--) {
            body.append('\n').append("    ".repeat(level)).append('}');
        }
        return body.toString();
    }

    private static String countingMethod(String statements) {
        return """
                class Counts {
                    int read() {
                        int total = 0;
                %s
                        return total;
                    }
                }
                """.formatted(statements.indent(8).stripTrailing());
    }

    private static String formalParameters(int count) {
        return IntStream.range(0, count)
                .mapToObj(number -> "int value" + number)
                .collect(Collectors.joining(", "));
    }

    private static void assertMaintainability(Defect defect, String fileName, Severity severity) {
        assertThat(defect.id()).isNotNull();
        assertThat(defect.engine()).isEqualTo(DetectionEngine.PMD_CPD);
        assertThat(defect.category()).isEqualTo(DefectType.MAINTAINABILITY);
        assertThat(defect.severity()).isEqualTo(severity);
        assertThat(defect.fileName()).isEqualTo(fileName);
    }

    private static String sourceWithMethodBody(String body) {
        return """
                class Example {
                    void check(boolean flag, boolean other) {
                %s
                    }
                }
                """.formatted(body.indent(8).stripTrailing());
    }

    private static void assertEmptyBranchDetails(Defect defect, String fileName) {
        assertThat(defect.id()).isNotNull();
        assertThat(defect.name()).isEqualTo(EMPTY_BRANCH);
        assertThat(defect.engine()).isEqualTo(DetectionEngine.PMD_CPD);
        assertThat(defect.category()).isEqualTo(DefectType.LOGIC);
        assertThat(defect.severity()).isEqualTo(Severity.MEDIUM);
        assertThat(defect.fileName()).isEqualTo(fileName);
        assertThat(defect.suggestedSolution()).contains("Implement the intended branch behavior",
                "without changing required program behavior", "Preserve any condition side effects");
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
