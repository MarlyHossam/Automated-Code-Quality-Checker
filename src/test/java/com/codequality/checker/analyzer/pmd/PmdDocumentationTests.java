package com.codequality.checker.analyzer.pmd;

import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.Severity;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.sourceforge.pmd.lang.ast.ParseException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.params.provider.Arguments.arguments;

class PmdDocumentationTests {
    private static final String MISSING = "Missing documentation";
    private static final String INSUFFICIENT = "Insufficient documentation";
    private static final String CALCULATE = "public int calculate(int price, int quantity) { return price * quantity; }";
    private static final String COMPLETE_CALCULATION = block("""
            Calculates the total.
            @param price Item price
            @param quantity Number of items
            @return Total cost
            """);

    private final PmdCpdAnalyzer analyzer = new PmdCpdAnalyzer();

    @ParameterizedTest(name = "{0}")
    @MethodSource("missingDocumentationCases")
    void reportsMissingJavadocAtTheDeclaration(
            String scenario, String source, int line, int column, String description) {
        assertThat(docs("Example.java", source)).singleElement().satisfies(defect -> {
            assertDocumentation(defect, MISSING, "Example.java", line, column);
            assertThat(defect.description()).isEqualTo(description);
            assertThat(defect.suggestedSolution()).contains("Add Javadoc", "formal parameter", "return value");
        });
    }

    static Stream<Arguments> missingDocumentationCases() {
        return Stream.of(
                arguments("public class", "public class Example {}", 1, 8,
                        "Public class Example is missing Javadoc."),
                arguments("public method", """
                        /** Performs calculations. */
                        public class Example {
                            public int calculate(int value) { return value; }
                        }
                        """, 3, 16, "Public method calculate is missing Javadoc."),
                arguments("public constructor", """
                        /** Holds a value. */
                        public class Example {
                            public Example(int value) {}
                        }
                        """, 3, 12, "Public constructor Example is missing Javadoc."),
                arguments("ordinary line comment", method("// Calculates.", CALCULATE), 3, 16,
                        "Public method calculate is missing Javadoc."),
                arguments("ordinary block comment", method("/* Calculates. */", CALCULATE), 3, 16,
                        "Public method calculate is missing Javadoc."),
                arguments("Markdown line comment outside Java 21 Javadoc syntax",
                        "/// Describes the type.\npublic class Example {}", 2, 8,
                        "Public class Example is missing Javadoc."),
                arguments("preceding method annotation", method("@Deprecated", CALCULATE), 3, 16,
                        "Public method calculate is missing Javadoc."),
                arguments("public nested class", """
                        class Example {
                            public static class Nested {}
                        }
                        """, 2, 19, "Public class Nested is missing Javadoc."));
    }

    @Test
    void reportsEachUndocumentedPublicDeclarationOnce() {
        String source = """
                public class Example {
                    public Example() {}
                    public void run() {}
                }
                """;

        assertThat(docs("Example.java", source)).extracting(Defect::name, Defect::lineNumber, Defect::description)
                .containsExactly(tuple(MISSING, 1, "Public class Example is missing Javadoc."),
                        tuple(MISSING, 2, "Public constructor Example is missing Javadoc."),
                        tuple(MISSING, 3, "Public method run is missing Javadoc."));
    }

    @Test
    void usesJavadocAttachedToTheCorrectDeclarationEvenWithAnnotations() {
        String source = """
                /** Holds a value. */
                public class Example {
                    /** Returns the value.
                     * @return The stored value
                     */
                    @Deprecated
                    public int read() { return 1; }

                    /** Field only. */
                    public int count;

                    public void update() {}
                }
                """;

        assertThat(docs("Example.java", source)).singleElement().satisfies(defect -> {
            assertDocumentation(defect, MISSING, "Example.java", 12, 17);
            assertThat(defect.description()).isEqualTo("Public method update is missing Javadoc.");
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "/** */",
        "/**     \n       \n */",
        "/**\n *\n * ***\n */",
        "/** <p>&nbsp;</p><!-- no visible text --> */"
    })
    void distinguishesEmptyJavadocFromMissingJavadoc(String comment) {
        String source = comment + "\npublic class Example {}";

        assertThat(docs("Example.java", source)).singleElement().satisfies(defect -> {
            assertThat(defect.name()).isEqualTo(INSUFFICIENT);
            assertThat(defect.description()).isEqualTo("Javadoc is incomplete: empty Javadoc.");
            assertThat(defect.lineNumber()).isEqualTo(1 + (int) comment.lines().count());
            assertThat(defect.suggestedSolution()).contains("empty Javadoc", "required parameter", "return value");
        });
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("incompleteCalculationCases")
    void consolidatesRequiredTagProblems(String scenario, String body, String problems) {
        assertIncomplete(method(block(body), CALCULATE), problems);
    }

    static Stream<Arguments> incompleteCalculationCases() {
        return Stream.of(
                arguments("one missing parameter", """
                        Calculates the total.
                        @param price Item price
                        @return Total cost
                        """, "missing @param quantity"),
                arguments("two missing parameters", """
                        Calculates the total.
                        @return Total cost
                        """, "missing @param price; missing @param quantity"),
                arguments("incorrect parameter name", """
                        Calculates the total.
                        @param price Item price
                        @param amount Number of items
                        @return Total cost
                        """, "missing @param quantity"),
                arguments("missing return", """
                        Calculates the total.
                        @param price Item price
                        @param quantity Number of items
                        """, "missing @return"),
                arguments("empty parameter and return", """
                        Calculates the total.
                        @param price
                        @param quantity Number of items
                        @return
                        """, "empty description for @param price; empty description for @return"),
                arguments("multiple problems on one declaration", """
                        Calculates the total.
                        @param price <p>&nbsp;</p>
                        """, "empty description for @param price; missing @param quantity; missing @return"));
    }

    @Test
    void requiresConstructorParametersButNoReturnTag() {
        String declaration = "public Example(int initialValue) { System.out.println(initialValue); }";

        assertIncomplete(method("/** Creates an example. */", declaration), "missing @param initialValue");
        assertThat(docs("Example.java", method(block("""
                Creates an example.
                @param initialValue The first value
                """), declaration))).isEmpty();
    }

    @Test
    void keepsTypeParameterTagsSeparateFromFormalParameters() {
        String declaration = "public <T> T identity(T value) { return value; }";
        assertIncomplete(method(block("""
                Returns the input.
                @param <T> The generic type
                @param <value> This is a type parameter tag
                @return The input
                """), declaration), "missing @param value");
        assertThat(docs("Example.java", method(block("""
                Returns the input.
                @param value The input
                @return The input
                """), declaration))).isEmpty();
    }

    @Test
    void acceptsVarargsArraysGenericsAndAnnotatedParameters() {
        String declaration = """
                public int count(@Deprecated String[] labels, java.util.List<String> items, int... extras) {
                    return labels.length + items.size() + extras.length;
                }
                """;
        assertThat(docs("Example.java", method(block("""
                Counts all entries.
                @param labels Group labels
                @param items Item names
                @param extras Additional values
                @return Number of entries
                """), declaration))).isEmpty();
    }

    @Test
    void acceptsMultilineDescriptionsWithInlineTagsHtmlAndUnicode() {
        String source = method(block("""
                Calculates a total.
                @param price
                    <em>Prix</em> en euros, for example {@code 7}
                @param quantity
                    Nombre d’articles
                @return
                    {@link java.lang.Integer the total} in euros
                """), CALCULATE);
        assertThat(docs("Example.java", source)).isEmpty();
    }

    @Test
    void acceptsAnInlineReturnAtTheStartOfTheMainDescription() {
        assertThat(docs("Example.java", method(block("""
                {@return the value multiplied by two}
                @param value {@code 7} or another input
                """), "public int doubleValue(int value) { return value * 2; }"))).isEmpty();

        assertIncomplete(method(block("""
                {@return }
                @param value Input
                """), "public int doubleValue(int value) { return value * 2; }"),
                "empty description for @return");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        """
        {@code
        @param price fake
        @param quantity fake
        @return fake
        }
        """,
        """
        <pre>
        @param price fake
        @param quantity fake
        @return fake
        </pre>
        """,
        """
        <!--
        @param price fake
        @param quantity fake
        @return fake
        -->
        """,
        "&#64;param price fake, &#64;param quantity fake, and {@code {@return fake}}"
    })
    void ignoresTagLikeTextInCodeMarkupAndEscapes(String example) {
        assertIncomplete(method(block("Calculates the total.\n" + example), CALCULATE),
                "missing @param price; missing @param quantity; missing @return");
    }

    @Test
    void acceptsCompleteJavadocAndRequiresNeitherParamNorReturnOnAZeroParameterVoidMethod() {
        String source = """
                /** Provides calculation operations. */
                public class Example {
                    /** Initializes a calculator. */
                    public Example() {}

                    %s

                    /** Clears the current state. */
                    public void clear() {}

                    /** Returns the default.
                     * @return The default value
                     */
                    public int defaultValue() { return 0; }
                }
                """.formatted((COMPLETE_CALCULATION + "\n" + CALCULATE).indent(4).stripTrailing());
        assertThat(docs("Example.java", source)).isEmpty();
    }

    @Test
    void excludesNonPublicDeclarationsFieldsAndLocals() {
        String source = """
                class Example {
                    public int field;
                    Example() {}
                    protected void change() {}
                    private void reset() {}
                    void run() {
                        int value = field;
                        System.out.println(value);
                    }
                    private static class Hidden {}
                    protected static class Accessible {}
                }
                """;

        assertThat(docs("Example.java", source)).isEmpty();
    }

    @Test
    void exemptsOnlyStructurallySimpleAccessors() {
        String source = """
                class Example {
                    private int value;
                    private int count;
                    private boolean ready;
                    private boolean empty;
                    public int getValue() { return this.value; }
                    public boolean isReady() { return ready; }
                    public void setValue(int value) { this.value = value; }
                    public int getCount() { return count + 1; }
                    public void setCount(int count) { this.count = Math.max(0, count); }
                    public boolean isEmpty() { return !empty; }
                    public int getTotal() { return value + count; }
                }
                """;

        assertThat(docs("Example.java", source)).extracting(Defect::name, Defect::lineNumber, Defect::description)
                .containsExactly(tuple(MISSING, 9, "Public method getCount is missing Javadoc."),
                        tuple(MISSING, 10, "Public method setCount is missing Javadoc."),
                        tuple(MISSING, 11, "Public method isEmpty is missing Javadoc."),
                        tuple(MISSING, 12, "Public method getTotal is missing Javadoc."));
    }

    @Test
    void acceptsVerifiedInheritedJavadocWithRenamedParameters() {
        String source = """
                interface Contract {
                    /**
                     * Calculates the result.
                     * @param value Input value
                     * @return Result
                     */
                    int calculate(int value);
                }
                class First implements Contract {
                    @Override public int calculate(int renamed) { return renamed; }
                }
                class Second extends First {
                    /** {@inheritDoc} */
                    @Override public int calculate(int input) { return input; }
                }
                """;

        assertThat(docs("Example.java", source)).isEmpty();
    }

    @Test
    void doesNotAssumeThatOverrideAnnotationsOrExternalSymbolsProvideJavadoc() {
        String source = """
                interface Contract { int calculate(int value); }
                class Example implements Contract {
                    @Override public int calculate(int value) { return value; }
                    @Override public String toString() { return "example"; }
                }
                """;

        assertThat(docs("Example.java", source)).extracting(Defect::name, Defect::lineNumber, Defect::description)
                .containsExactly(tuple(MISSING, 1, "Public method calculate is missing Javadoc."),
                        tuple(MISSING, 3, "Public method calculate is missing Javadoc."),
                        tuple(MISSING, 4, "Public method toString is missing Javadoc."));
    }

    @Test
    void verifiesSameFileSuperclassInheritanceAndInlineTagDescriptions() {
        String source = """
                class Parent {
                    /** Calculates a value.
                     * @param original The input
                     * @return The result
                     */
                    public int calculate(int original) { return original; }
                }
                class Child extends Parent {
                    /** Extends {@inheritDoc} with a different implementation.
                     * @param input {@inheritDoc}
                     * @return {@inheritDoc}
                     */
                    @Override public int calculate(int input) { return input + 1; }

                    /** Gives an independent overload. */
                    public int calculate(String input) { return input.length(); }
                }
                """;
        assertThat(docs("Example.java", source)).extracting(Defect::name, Defect::lineNumber, Defect::description)
                .containsExactly(tuple(INSUFFICIENT, 16, "Javadoc is incomplete: missing @param input; missing @return."));
    }

    @Test
    void keepsIncompleteAndUnverifiableOverridesDistinguishable() {
        String source = """
                interface Contract {
                    /** Computes a value.
                     * @param input Input
                     */
                    int calculate(int input);
                }
                class Example implements Contract {
                    /** {@inheritDoc} */
                    @Override public int calculate(int input) { return input; }

                    /** {@inheritDoc} */
                    @Override public String toString() { return "example"; }
                }
                """;
        assertThat(docs("Example.java", source)).extracting(Defect::name, Defect::lineNumber, Defect::description)
                .containsExactly(tuple(INSUFFICIENT, 5, "Javadoc is incomplete: missing @return."),
                        tuple(INSUFFICIENT, 9, "Javadoc is incomplete: empty Javadoc."),
                        tuple(INSUFFICIENT, 12, "Javadoc is incomplete: empty Javadoc."));
    }

    @Test
    void doesNotExemptAccessorNamesWithSideEffectsValidationOrShadowedWrites() {
        String source = """
                class Example {
                    private int value;
                    public int getValue() { System.out.println(value); return value; }
                    public void setValue(int value) { if (value < 0) { return; } this.value = value; }
                    public void setValue(long value) { value = value; }
                }
                """;
        assertThat(docs("Example.java", source)).extracting(Defect::name, Defect::lineNumber)
                .containsExactly(tuple(MISSING, 3), tuple(MISSING, 4), tuple(MISSING, 5));
    }

    @Test
    void appliesConservativeTypeScopeButIncludesImplicitPublicInterfaceMethods() {
        String source = """
                class Example {
                    public static class Nested {}
                    public interface Contract { int apply(int value); }
                    public enum Mode { ACTIVE; Mode() {} }
                    public record Entry(int count) {}
                    public @interface Marker { String value(); }
                }
                """;

        assertThat(docs("Example.java", source)).extracting(Defect::name, Defect::lineNumber, Defect::description)
                .containsExactly(tuple(MISSING, 2, "Public class Nested is missing Javadoc."),
                        tuple(MISSING, 3, "Public method apply is missing Javadoc."));
    }

    @Test
    void checksPublicCompactConstructorPresenceWithoutRequiringImplicitParameterTags() {
        String source = """
                public record Example(int value) {
                    public Example {}
                }
                """;

        assertThat(docs("Example.java", source)).singleElement().satisfies(defect -> {
            assertDocumentation(defect, MISSING, "Example.java", 2, 12);
            assertThat(defect.description()).isEqualTo("Public constructor Example is missing Javadoc.");
        });
        assertThat(docs("Example.java", source.replace("    public Example", "    /** Validates the value. */\n    public Example")))
                .isEmpty();
    }

    @Test
    void checksExplicitCanonicalRecordConstructorParameters() {
        String source = """
                public record Example(int value) {
                    /** Creates an example. */
                    public Example(int value) { this.value = value; }
                }
                """;
        assertIncomplete(source, "missing @param value");
    }

    @ParameterizedTest
    @ValueSource(strings = {"Example.JAVA", "Example:?.java"})
    void preservesSubmittedFilenameAndCrLfLocations(String fileName) {
        String source = "/** Un exemple documenté. */\r\npublic class Example {\r\n    public void run() {}\r\n}\r\n";

        assertThat(docs(fileName, source)).singleElement()
                .satisfies(defect -> assertDocumentation(defect, MISSING, fileName, 3, 17));
    }

    @Test
    void ignoresJavadocLikeTextInJavaStringsAndTextBlocks() {
        String source = """
                class Example {
                    public String asString() {
                        return "/** @return false documentation */";
                    }
                    public String asBlock() {
                        return \"""
                                /** Example
                                 * @param price fake
                                 * @return fake
                                 */
                                \""";
                    }
                }
                """;

        assertThat(docs("Example.java", source)).extracting(Defect::name, Defect::lineNumber)
                .containsExactly(tuple(MISSING, 2), tuple(MISSING, 5));
    }

    @Test
    void handlesMalformedInlineMarkupWithoutFailingJavaAnalysis() {
        assertIncomplete(method(block("""
                Calculates the total.
                @param price Item price
                @param quantity Number of items
                @return {@link java.lang.Integer
                """), CALCULATE), "empty description for @return");
    }

    @Test
    void keepsMalformedJavaFailuresDistinguishable() {
        assertThatThrownBy(() -> analyzer.analyze("Broken.java", "public class Broken { public void run( { }"))
                .isInstanceOf(PmdAnalysisException.class)
                .hasCauseInstanceOf(ParseException.class);
    }

    @Test
    void preservesEarlierFindingsAtTheSameDeclarationAndElsewhereInTheFile() {
        String source = """
                class Example {
                    private int staleField = 3;
                    public void Check(int first, int second, int third, int fourth, int fifth, int sixth, int seventh) {
                        int BadLocal = 1;
                        if (first > 0) {
                            if (second > 0) {
                                if (third > 0) {}
                            }
                        }
                        %s
                    }
                    /** Applies a value. */
                    public void apply(int value) { System.out.println(value); }
                }
                """.formatted("System.out.println(first); ".repeat(55).stripTrailing());

        var findings = analyzer.analyzePmd("Mixed.JAVA", source);
        assertThat(findings).allSatisfy(defect -> {
            assertThat(defect.fileName()).isEqualTo("Mixed.JAVA");
            assertThat(defect.engine()).isNull();
            assertThat(defect.suggestedSolution()).isNotBlank();
        }).extracting(Defect::name, Defect::category, Defect::severity, Defect::lineNumber, Defect::columnNumber)
                .containsExactlyInAnyOrder(
                        tuple("Unused private field", DefectType.VARIABLE_DATA, Severity.LOW, 2, 17),
                        tuple("Poor method naming convention", DefectType.MAINTAINABILITY, Severity.LOW, 3, 17),
                        tuple("Long method", DefectType.MAINTAINABILITY, Severity.MEDIUM, 3, 17),
                        tuple("Excessive method parameters", DefectType.MAINTAINABILITY, Severity.MEDIUM, 3, 22),
                        tuple(MISSING, DefectType.MAINTAINABILITY, Severity.LOW, 3, 17),
                        tuple("Unused local variable", DefectType.VARIABLE_DATA, Severity.LOW, 4, 13),
                        tuple("Poor local variable naming convention", DefectType.MAINTAINABILITY, Severity.LOW, 4, 13),
                        tuple("Empty conditional branch", DefectType.LOGIC, Severity.MEDIUM, 7, 17),
                        tuple("Excessive nested conditional statements", DefectType.MAINTAINABILITY, Severity.MEDIUM, 7, 17),
                        tuple(INSUFFICIENT, DefectType.MAINTAINABILITY, Severity.LOW, 13, 17));
        assertThat(findings).extracting(Defect::id).doesNotContainNull().doesNotHaveDuplicates();
    }

    @Test
    void keepsRepeatedDocumentationRequestsIndependent() {
        String undocumented = "public class Example {}";
        var first = docs("Example.java", undocumented);
        assertThat(docs("Example.java", method(COMPLETE_CALCULATION, CALCULATE))).isEmpty();

        assertThat(first).hasSize(1);
        assertThat(docs("Example.java", undocumented))
                .usingRecursiveFieldByFieldElementComparatorIgnoringFields("id")
                .containsExactlyElementsOf(first);
    }

    @Test
    void keepsConcurrentDocumentationRequestsIndependent() throws Exception {
        var start = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var missing = executor.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return docs("Missing.java", "public class Missing {}");
            });
            var insufficient = executor.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return docs("Incomplete.JAVA", "/** */\npublic class Incomplete {}");
            });

            assertThat(missing.get(20, TimeUnit.SECONDS)).singleElement()
                    .satisfies(defect -> assertDocumentation(defect, MISSING, "Missing.java", 1, 8));
            assertThat(insufficient.get(20, TimeUnit.SECONDS)).singleElement()
                    .satisfies(defect -> assertDocumentation(defect, INSUFFICIENT, "Incomplete.JAVA", 2, 8));
        }
    }

    private void assertIncomplete(String source, String problems) {
        assertThat(docs("Example.java", source)).singleElement().satisfies(defect -> {
            assertThat(defect.name()).isEqualTo(INSUFFICIENT);
            assertThat(defect.category()).isEqualTo(DefectType.MAINTAINABILITY);
            assertThat(defect.severity()).isEqualTo(Severity.LOW);
            assertThat(defect.engine()).isNull();
            assertThat(defect.fileName()).isEqualTo("Example.java");
            assertThat(defect.description()).isEqualTo("Javadoc is incomplete: " + problems + ".");
        });
    }

    private List<Defect> docs(String fileName, String source) {
        return analyzer.analyze(fileName, source).stream()
                .filter(defect -> MISSING.equals(defect.name()) || INSUFFICIENT.equals(defect.name()))
                .toList();
    }

    private static String method(String documentation, String declaration) {
        return "class Example {\n" + (documentation + "\n" + declaration).indent(4) + "}\n";
    }

    private static String block(String body) {
        return "/**\n" + body.lines().map(line -> " * " + line).collect(Collectors.joining("\n")) + "\n */";
    }

    private static void assertDocumentation(Defect defect, String name, String fileName, int line, int column) {
        assertThat(defect.id()).isNotNull();
        assertThat(defect.name()).isEqualTo(name);
        assertThat(defect.category()).isEqualTo(DefectType.MAINTAINABILITY);
        assertThat(defect.severity()).isEqualTo(Severity.LOW);
        assertThat(defect.engine()).isNull();
        assertThat(defect.fileName()).isEqualTo(fileName);
        assertThat(defect.lineNumber()).isEqualTo(line);
        assertThat(defect.columnNumber()).isEqualTo(column);
    }
}
